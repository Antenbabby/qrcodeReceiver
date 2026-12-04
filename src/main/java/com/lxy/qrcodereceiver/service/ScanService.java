package com.lxy.qrcodereceiver.service;

import com.lxy.qrcodereceiver.capture.QrScanner;
import com.lxy.qrcodereceiver.capture.ScreenGrabber;
import com.lxy.qrcodereceiver.core.QrTransferSession;
import com.lxy.qrcodereceiver.core.QrTransferSession.FeedResult;
import com.lxy.qrcodereceiver.core.RestoredPayload;
import com.lxy.qrcodereceiver.logging.ReceiverLog;
import com.lxy.qrcodereceiver.platform.Platform;
import com.lxy.qrcodereceiver.protocol.FrameParser;
import com.lxy.qrcodereceiver.protocol.FrameSummary;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ScanService {
    public interface Listener {
        void onStatus(String message);

        void onProgress(int received, int total);

        void onComplete(RestoredPayload payload);

        void onError(String message);
    }

    private final ScreenGrabber grabber;
    private final QrScanner scanner;
    private final QrTransferSession session = new QrTransferSession();
    private final long intervalMs;
    private final Listener listener;
    private final ScheduledExecutorService executor;
    private final AtomicBoolean scanning = new AtomicBoolean();
    private final AtomicBoolean busy = new AtomicBoolean();
    private volatile ScheduledFuture<?> scanTask;
    private String lastFrameLog;
    private String lastFeedLog;

    public ScanService(ScreenGrabber grabber, QrScanner scanner, long intervalMs, Listener listener) {
        this.grabber = grabber;
        this.scanner = scanner;
        this.intervalMs = intervalMs;
        this.listener = listener;
        this.executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "qr-screen-scan");
            thread.setDaemon(true);
            return thread;
        });
    }

    public boolean isScanning() {
        return scanning.get();
    }

    public void start() {
        if (!scanning.compareAndSet(false, true)) {
            return;
        }
        session.reset();
        lastFrameLog = null;
        lastFeedLog = null;
        ReceiverLog.info("开始连续扫码：间隔 " + intervalMs + "ms，截屏方式 " + grabber.describe()
                + "，屏幕数 " + grabber.screenCount());
        listener.onStatus("开始录屏扫码，等待二维码…");
        scanTask = executor.scheduleWithFixedDelay(() -> scanTick(false), 0, intervalMs, TimeUnit.MILLISECONDS);
    }

    public void stop() {
        if (!scanning.compareAndSet(true, false)) {
            return;
        }
        cancelScanTask();
        ReceiverLog.info("停止连续扫码");
        listener.onStatus("已停止扫码");
    }

    public void toggle() {
        if (scanning.get()) {
            stop();
        } else {
            start();
        }
    }

    public void scanOnce() {
        if (executor.isShutdown()) {
            return;
        }
        ReceiverLog.info("手动扫描一次");
        try {
            executor.execute(() -> scanTick(true));
        } catch (RejectedExecutionException ignored) {
        }
    }

    public void shutdown() {
        stop();
        executor.shutdownNow();
    }

    private void scanTick(boolean manual) {
        if (!manual && !scanning.get()) {
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            return;
        }
        try {
            boolean sawFrame = false;
            List<BufferedImage> images = grabber.capture();
            if (images.isEmpty() || images.stream().allMatch(ScreenGrabber::isLikelyBlank)) {
                ReceiverLog.warn("截屏结果为全黑。" + Platform.screenCaptureHint());
                listener.onError("截屏结果为全黑。" + Platform.screenCaptureHint());
                stopFromWorker();
                return;
            }
            if (manual) {
                ReceiverLog.info("截取到 " + images.size() + " 个屏幕（"
                        + ScreenGrabber.summarizeSizes(images) + "），开始识别");
            }
            for (BufferedImage image : images) {
                long scanStarted = System.nanoTime();
                List<byte[]> decodedFrames = scanner.scan(image);
                long scanMs = (System.nanoTime() - scanStarted) / 1_000_000;
                if (manual && decodedFrames.isEmpty()) {
                    ReceiverLog.info("本屏识别耗时 " + scanMs + "ms，未发现二维码");
                }
                for (byte[] frame : decodedFrames) {
                    if (!FrameParser.hasFramePrefix(frame)) {
                        String summary = FrameSummary.describe(frame);
                        if (!summary.equals(lastFrameLog)) {
                            ReceiverLog.info("二维码不是协议帧（识别 " + scanMs + "ms）: " + summary);
                            lastFrameLog = summary;
                        }
                        continue;
                    }
                    sawFrame = true;
                    String summary = FrameSummary.describe(frame);
                    if (!summary.equals(lastFrameLog)) {
                        ReceiverLog.info("识别到协议帧（识别 " + scanMs + "ms）: " + summary);
                        lastFrameLog = summary;
                    }
                    FeedResult result = session.accept(frame);
                    logFeedResult(result);
                    handle(result);
                    if (result.status() == QrTransferSession.Status.COMPLETE) {
                        session.reset();
                        ReceiverLog.info("本次传输结束，会话已重置");
                        if (scanning.get()) {
                            stopFromWorker();
                        }
                        return;
                    }
                }
            }
            if (manual && !scanning.get()) {
                String message = sawFrame
                        ? "单次扫描完成，数据尚未齐套；请用“开始扫码”等待其余帧"
                        : "单次扫描完成，未发现二维码";
                ReceiverLog.info(message);
                listener.onStatus(message);
            }
        } catch (RuntimeException e) {
            ReceiverLog.error("扫码失败: " + e);
            listener.onError("扫码失败: " + e.getMessage());
            stopFromWorker();
        } finally {
            busy.set(false);
        }
    }

    private void logFeedResult(FeedResult result) {
        String line;
        switch (result.status()) {
            case IGNORED -> line = "忽略帧: " + result.message();
            case PROGRESS -> line = "组包进度 " + result.receivedFrames() + "/"
                    + result.totalFrames() + " - " + result.message();
            case COMPLETE -> line = "组包完成: " + describePayload(result.payload());
            case ERROR -> line = "组包错误: " + result.message();
            default -> line = result.message();
        }
        if (line.equals(lastFeedLog)) {
            return;
        }
        lastFeedLog = line;
        if (result.status() == QrTransferSession.Status.ERROR) {
            ReceiverLog.error(line);
        } else {
            ReceiverLog.info(line);
        }
    }

    private static String describePayload(RestoredPayload payload) {
        return payload.type() + " " + payload.data().length + "B"
                + (payload.fileName() != null
                ? " name=\"" + FrameSummary.sanitize(payload.fileName()) + "\""
                : "");
    }

    private void handle(FeedResult result) {
        switch (result.status()) {
            case IGNORED -> {
                // 屏幕上的无关二维码或重复帧，保持安静。
            }
            case PROGRESS -> {
                listener.onProgress(result.receivedFrames(), result.totalFrames());
                listener.onStatus(result.message());
            }
            case COMPLETE -> {
                listener.onProgress(result.totalFrames(), result.totalFrames());
                listener.onStatus("接收完成");
                listener.onComplete(result.payload());
            }
            case ERROR -> listener.onError(result.message());
        }
    }

    private void stopFromWorker() {
        if (!scanning.compareAndSet(true, false)) {
            return;
        }
        cancelScanTask();
        ReceiverLog.info("连续扫码已停止");
        listener.onStatus("已停止扫码");
    }

    private void cancelScanTask() {
        ScheduledFuture<?> task = scanTask;
        if (task != null) {
            task.cancel(false);
            scanTask = null;
        }
    }
}

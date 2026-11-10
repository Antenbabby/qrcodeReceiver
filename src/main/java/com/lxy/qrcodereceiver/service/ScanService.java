package com.lxy.qrcodereceiver.service;

import com.lxy.qrcodereceiver.capture.QrScanner;
import com.lxy.qrcodereceiver.capture.ScreenGrabber;
import com.lxy.qrcodereceiver.core.QrTransferSession;
import com.lxy.qrcodereceiver.core.QrTransferSession.FeedResult;
import com.lxy.qrcodereceiver.core.RestoredPayload;
import com.lxy.qrcodereceiver.protocol.FrameParser;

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
        listener.onStatus("开始录屏扫码，等待二维码…");
        scanTask = executor.scheduleWithFixedDelay(() -> scanTick(false), 0, intervalMs, TimeUnit.MILLISECONDS);
    }

    public void stop() {
        if (!scanning.compareAndSet(true, false)) {
            return;
        }
        cancelScanTask();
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
            for (BufferedImage image : images) {
                for (byte[] frame : scanner.scan(image)) {
                    if (!FrameParser.hasFramePrefix(frame)) {
                        continue;
                    }
                    sawFrame = true;
                    FeedResult result = session.accept(frame);
                    handle(result);
                    if (result.status() == QrTransferSession.Status.COMPLETE) {
                        session.reset();
                        if (scanning.get()) {
                            stopFromWorker();
                        }
                        return;
                    }
                }
            }
            if (manual && !scanning.get()) {
                listener.onStatus(sawFrame ? "单次扫描完成，数据尚未齐套" : "单次扫描完成，未发现二维码");
            }
        } catch (RuntimeException e) {
            listener.onError("扫码失败: " + e.getMessage());
            stopFromWorker();
        } finally {
            busy.set(false);
        }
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

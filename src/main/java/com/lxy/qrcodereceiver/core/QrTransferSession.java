package com.lxy.qrcodereceiver.core;

import com.github.luben.zstd.ZstdInputStream;
import com.lxy.qrcodereceiver.protocol.DataFrame;
import com.lxy.qrcodereceiver.protocol.Frame;
import com.lxy.qrcodereceiver.protocol.FrameParser;
import com.lxy.qrcodereceiver.protocol.InvalidFrame;
import com.lxy.qrcodereceiver.protocol.MetaFrame;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.TreeMap;

/**
 * 一次传输的组包状态机：
 * META 建立传输 → 数据帧按序号去重收集 → 齐套后按序拼接、校验 z → zstd 解压、校验 r → 还原文本/文件。
 */
public final class QrTransferSession {

    public enum Status {
        /** 与本次传输无关的二维码，忽略。 */
        IGNORED,
        /** 已接收部分帧，继续等待。 */
        PROGRESS,
        /** 本次传输完成，payload 可用。 */
        COMPLETE,
        /** 数据不合法或校验失败，会话已重置。 */
        ERROR
    }

    public record FeedResult(Status status, String message, int receivedFrames, int totalFrames,
                             RestoredPayload payload) {
    }

    private static final int MAX_RESTORED_BYTES = 256 * 1024 * 1024;
    private static final int MAX_PENDING_FRAMES = 4096;

    private final TreeMap<Integer, byte[]> parts = new TreeMap<>();
    private final TreeMap<Integer, byte[]> pendingParts = new TreeMap<>();
    private MetaFrame meta;
    private String signature;
    private boolean complete;
    private int pendingTotal = -1;

    public synchronized FeedResult accept(byte[] frameBytes) {
        if (complete) {
            return result(Status.IGNORED, "本次传输已完成，忽略后续帧", parts.size(), totalFrames());
        }
        Frame frame = FrameParser.parse(frameBytes);
        if (frame instanceof InvalidFrame invalid) {
            return result(Status.IGNORED, "忽略无效帧: " + invalid.reason(), parts.size(), totalFrames());
        }
        if (frame instanceof MetaFrame metaFrame) {
            return acceptMeta(metaFrame);
        }
        return acceptData((DataFrame) frame);
    }

    public synchronized void reset() {
        resetState();
        pendingParts.clear();
        pendingTotal = -1;
    }

    public synchronized boolean isComplete() {
        return complete;
    }

    private FeedResult acceptMeta(MetaFrame incoming) {
        String incomingSignature = incoming.signature();
        if (meta != null && incomingSignature.equals(signature)) {
            if (incoming.totalFrames() == 1 && incoming.payload().length > 0) {
                return restore(incoming.payload());
            }
            FeedResult completed = tryComplete();
            return completed != null ? completed : progress();
        }
        if (meta != null) {
            resetState();
        }
        meta = incoming;
        signature = incomingSignature;

        int cached = 0;
        if (pendingTotal == incoming.totalFrames()) {
            for (var entry : pendingParts.entrySet()) {
                if (entry.getKey() >= 1 && entry.getKey() <= incoming.totalFrames()) {
                    parts.putIfAbsent(entry.getKey(), entry.getValue());
                }
            }
            cached = parts.size();
        }
        pendingParts.clear();
        pendingTotal = -1;

        if (incoming.totalFrames() == 1) {
            parts.clear();
            if (incoming.payload().length == 0) {
                if (!incoming.zstd() && incoming.compressedLength() == 0) {
                    return restore(new byte[0]);
                }
                return fail("单帧 META 未携带压缩数据");
            }
            return restore(incoming.payload());
        }

        FeedResult completed = tryComplete();
        if (completed != null) {
            return completed;
        }
        long receivedBytes = payloadBytes();
        long totalBytes = incoming.compressedLength();
        String message = cached > 0
                ? "收到元信息帧，已并入 " + cached + " 个数据帧（载荷 "
                + receivedBytes + (totalBytes >= 0 ? "/" + totalBytes : "") + " 字节）"
                : "收到元信息帧，共 " + incoming.totalFrames() + " 帧";
        return result(Status.PROGRESS, message, parts.size(), incoming.totalFrames());
    }

    private FeedResult acceptData(DataFrame frame) {
        if (meta == null) {
            if (pendingTotal != -1 && pendingTotal != frame.total()) {
                pendingParts.clear();
            }
            pendingTotal = frame.total();
            if (pendingParts.size() < MAX_PENDING_FRAMES) {
                pendingParts.putIfAbsent(frame.sequence(), frame.payload());
            }
            return result(Status.IGNORED,
                    "数据帧先于元信息帧到达，已缓存 seq=" + frame.sequence() + "/" + frame.total(),
                    pendingParts.size(), frame.total());
        }
        if (meta.totalFrames() == 1) {
            return result(Status.IGNORED, "单帧传输不需要数据帧，已忽略", 1, 1);
        }
        if (frame.total() != meta.totalFrames()) {
            return result(Status.IGNORED, "数据帧总帧数与元信息不一致，已忽略",
                    parts.size(), meta.totalFrames());
        }
        if (parts.containsKey(frame.sequence())) {
            return result(Status.PROGRESS, "重复帧 " + frame.sequence() + "，已忽略",
                    parts.size(), meta.totalFrames());
        }

        parts.put(frame.sequence(), frame.payload());
        FeedResult completed = tryComplete();
        return completed != null ? completed : progress();
    }

    private FeedResult tryComplete() {
        if (meta == null || parts.isEmpty()) {
            return null;
        }
        long compressedLength = meta.compressedLength();
        long receivedBytes = payloadBytes();
        if (compressedLength >= 0) {
            if (receivedBytes < compressedLength) {
                return null;
            }
            if (receivedBytes > compressedLength) {
                return fail("数据帧载荷总长 " + receivedBytes
                        + " 超过声明 z=" + compressedLength);
            }
        } else if (!hasAllFramesForUnknownLength()) {
            return null;
        }
        if (!hasContiguousSequences()) {
            return fail("帧序号不连续");
        }
        byte[] assembled = assemble();
        if (assembled == null) {
            return fail("拼包结果超过上限 " + MAX_RESTORED_BYTES + " 字节");
        }
        if (compressedLength >= 0 && assembled.length != compressedLength) {
            return fail("拼包长度 " + assembled.length + " 与声明 z=" + compressedLength + " 不一致");
        }
        return restore(assembled);
    }

    private boolean hasAllFramesForUnknownLength() {
        int total = meta.totalFrames();
        if (parts.size() == total && parts.firstKey() == 1 && parts.lastKey() == total) {
            return true;
        }
        return total > 1
                && parts.size() == total - 1
                && parts.firstKey() == 2
                && parts.lastKey() == total;
    }

    private boolean hasContiguousSequences() {
        int expected = parts.firstKey();
        for (int sequence : parts.keySet()) {
            if (sequence != expected) {
                return false;
            }
            expected++;
        }
        return true;
    }

    private long payloadBytes() {
        long total = 0;
        for (byte[] payload : parts.values()) {
            total += payload.length;
        }
        return total;
    }

    private FeedResult progress() {
        long receivedBytes = payloadBytes();
        long totalBytes = meta.compressedLength();
        String message = totalBytes >= 0
                ? "已接收 " + parts.size() + " 个数据帧，载荷 "
                + receivedBytes + "/" + totalBytes + " 字节"
                : "已接收 " + parts.size() + "/" + meta.totalFrames() + " 帧";
        return result(Status.PROGRESS, message, parts.size(), meta.totalFrames());
    }

    private byte[] assemble() {
        long totalLength = 0;
        for (byte[] part : parts.values()) {
            totalLength += part.length;
            if (totalLength > MAX_RESTORED_BYTES) {
                return null;
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.min(totalLength, 1 << 20));
        for (byte[] part : parts.values()) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private FeedResult restore(byte[] compressed) {
        byte[] restored;
        if (meta.zstd()) {
            try {
                restored = decompress(compressed);
            } catch (IOException e) {
                return fail("zstd 解压失败: " + e.getMessage());
            }
        } else {
            restored = compressed;
        }
        long originalLength = meta.originalLength();
        if (originalLength >= 0 && restored.length != originalLength) {
            return fail("还原长度 " + restored.length + " 与声明 r=" + originalLength + " 不一致");
        }
        complete = true;
        RestoredPayload payload = new RestoredPayload(meta.type(), restored, meta.charset(), meta.fileName());
        return new FeedResult(Status.COMPLETE, "接收完成", meta.totalFrames(), meta.totalFrames(), payload);
    }

    private static byte[] decompress(byte[] compressed) throws IOException {
        try (InputStream in = new ZstdInputStream(new ByteArrayInputStream(compressed))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(compressed.length * 2, 1 << 20));
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                if ((long) out.size() + read > MAX_RESTORED_BYTES) {
                    throw new IOException("解压结果超过上限 " + MAX_RESTORED_BYTES + " 字节");
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }

    private FeedResult fail(String message) {
        int received = parts.size();
        int total = totalFrames();
        resetState();
        return new FeedResult(Status.ERROR, message, received, total, null);
    }

    private void resetState() {
        parts.clear();
        meta = null;
        signature = null;
        complete = false;
    }

    private int totalFrames() {
        return meta == null ? 0 : meta.totalFrames();
    }

    private static FeedResult result(Status status, String message, int received, int total) {
        return new FeedResult(status, message, received, total, null);
    }
}

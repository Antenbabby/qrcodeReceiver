package com.lxy.qrcodereceiver.protocol;

import java.nio.charset.Charset;
import java.util.Map;

/**
 * 元信息帧。payload 仅在 totalFrames == 1 时携带整段压缩数据。
 */
public record MetaFrame(
        PayloadType type,
        boolean zstd,
        long originalLength,
        long compressedLength,
        int totalFrames,
        Charset charset,
        String fileName,
        byte[] payload,
        Map<String, String> attributes) implements Frame {

    public String signature() {
        return type + "|" + zstd + "|" + originalLength + "|" + compressedLength + "|"
                + totalFrames + "|" + charset.name() + "|" + (fileName == null ? "" : fileName);
    }
}

package com.lxy.qrcodereceiver.protocol;

import java.nio.charset.StandardCharsets;

public final class FrameSummary {
    private FrameSummary() {
    }

    public static String describe(byte[] raw) {
        Frame frame = FrameParser.parse(raw);
        if (frame instanceof MetaFrame meta) {
            StringBuilder text = new StringBuilder("META type=").append(meta.type())
                    .append(" n=").append(meta.totalFrames())
                    .append(" z=").append(meta.compressedLength())
                    .append(" r=").append(meta.originalLength())
                    .append(" zstd=").append(meta.zstd())
                    .append(" enc=").append(meta.charset().name())
                    .append(" payload=").append(meta.payload().length).append("B");
            if (meta.fileName() != null) {
                text.append(" name=\"").append(sanitize(meta.fileName())).append('"');
            }
            return text.toString();
        }
        if (frame instanceof DataFrame data) {
            return "DATA seq=" + data.sequence() + "/" + data.total()
                    + " payload=" + data.payload().length + "B";
        }
        if (frame instanceof InvalidFrame invalid) {
            return "非协议/无效帧(" + invalid.reason() + ") len=" + raw.length
                    + " preview=\"" + preview(raw) + "\"";
        }
        return "帧 len=" + raw.length;
    }

    public static String preview(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        String text = new String(raw, 0, Math.min(raw.length, 64), StandardCharsets.ISO_8859_1);
        return sanitize(text);
    }

    public static String sanitize(String value) {
        return value.replaceAll("\\p{Cntrl}", ".");
    }
}

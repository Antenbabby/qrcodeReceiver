package com.lxy.qrcodereceiver.protocol;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 解析二维码原始字节。
 *
 * <pre>
 * META 帧: M|t=text|zstd=1|r=&lt;原始长度&gt;|z=&lt;压缩长度&gt;|n=&lt;总帧数&gt;|enc=UTF-8|name=&lt;文件名&gt;\n&lt;压缩数据&gt;
 * 数据帧:  D|序号|总帧数|&lt;载荷&gt;
 * </pre>
 *
 * 单帧传输时也兼容 META 头部后不带换行、直接拼接压缩数据的形式：按尾部 z 字节截取载荷。
 */
public final class FrameParser {
    public static final int MAX_TOTAL_FRAMES = 65_535;

    private static final byte META_PREFIX = (byte) 'M';
    private static final byte DATA_PREFIX = (byte) 'D';
    private static final int HEADER_SCAN_LIMIT = 8192;

    private FrameParser() {
    }

    public static boolean hasFramePrefix(byte[] raw) {
        return raw != null && raw.length > 0 && (raw[0] == META_PREFIX || raw[0] == DATA_PREFIX);
    }

    public static Frame parse(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return new InvalidFrame("空帧");
        }
        if (raw[0] == META_PREFIX) {
            return parseMeta(raw);
        }
        if (raw[0] == DATA_PREFIX) {
            return parseData(raw);
        }
        return new InvalidFrame("未知帧前缀");
    }

    private static Frame parseMeta(byte[] raw) {
        int newline = -1;
        int searchLimit = Math.min(raw.length, HEADER_SCAN_LIMIT);
        for (int i = 1; i < searchLimit; i++) {
            if (raw[i] == '\n') {
                newline = i;
                break;
            }
        }
        int headerEnd = newline >= 0 ? newline : printableHeaderEnd(raw);
        Map<String, String> attributes = parseAttributes(raw, 1, Math.max(1, headerEnd));

        Integer previewTotal = parsePositiveInt(attr(attributes, "n", "total", "count"));
        if (!isPlausibleHeader(attributes) || (previewTotal != null && previewTotal == 1)) {
            Long previewZ = parseLeadingLong(attr(attributes, "z", "zlen"));
            if (previewZ != null && previewZ <= raw.length - 1L) {
                int alternateEnd = raw.length - previewZ.intValue();
                Map<String, String> alternate = parseAttributes(raw, 1, Math.max(1, alternateEnd));
                if (isPlausibleHeader(alternate)) {
                    attributes = alternate;
                    headerEnd = alternateEnd;
                }
            }
        }

        Integer totalFrames = parsePositiveInt(attr(attributes, "n", "total", "count"));
        if (totalFrames == null) {
            return new InvalidFrame("META 缺少有效的总帧数 n");
        }
        if (totalFrames > MAX_TOTAL_FRAMES) {
            return new InvalidFrame("总帧数超过上限 " + MAX_TOTAL_FRAMES);
        }

        PayloadType type = PayloadType.fromToken(attr(attributes, "t", "type"));
        if (type == null) {
            return new InvalidFrame("META 缺少有效的类型 t=text|file");
        }

        long originalLength = parseNonNegativeLong(attr(attributes, "r", "rlen", "raw"), -1);
        long compressedLength = parseNonNegativeLong(attr(attributes, "z", "zlen"), -1);
        boolean zstd = parseBoolean(attr(attributes, "zstd", "compressed"), true);

        String encodingName = attr(attributes, "enc", "encoding", "charset");
        Charset charset;
        try {
            charset = encodingName == null || encodingName.isBlank()
                    ? StandardCharsets.UTF_8
                    : Charset.forName(encodingName.strip());
        } catch (RuntimeException e) {
            return new InvalidFrame("不支持的文本编码: " + encodingName);
        }

        byte[] payload;
        if (totalFrames == 1) {
            payload = singleFramePayload(raw, newline, headerEnd, compressedLength);
            if (payload == null) {
                return new InvalidFrame("声明的压缩长度 z 超出帧长度");
            }
        } else {
            payload = new byte[0];
        }

        return new MetaFrame(type, zstd, originalLength, compressedLength, totalFrames,
                charset, attr(attributes, "name", "filename"), payload, Map.copyOf(attributes));
    }

    private static Frame parseData(byte[] raw) {
        if (raw.length < 2 || raw[1] != '|') {
            return new InvalidFrame("数据帧格式错误");
        }
        int sequenceEnd = indexOf(raw, (byte) '|', 2);
        if (sequenceEnd < 0) {
            return new InvalidFrame("数据帧缺少序号");
        }
        int totalEnd = indexOf(raw, (byte) '|', sequenceEnd + 1);
        if (totalEnd < 0) {
            return new InvalidFrame("数据帧缺少总帧数");
        }
        Integer sequence = parseAsciiInt(raw, 2, sequenceEnd);
        Integer total = parseAsciiInt(raw, sequenceEnd + 1, totalEnd);
        if (sequence == null || total == null) {
            return new InvalidFrame("数据帧序号不是数字");
        }
        if (total < 1 || total > MAX_TOTAL_FRAMES) {
            return new InvalidFrame("数据帧总帧数无效");
        }
        if (sequence < 1 || sequence > total) {
            return new InvalidFrame("数据帧序号超出范围");
        }
        byte[] payload = Arrays.copyOfRange(raw, totalEnd + 1, raw.length);
        return new DataFrame(sequence, total, payload);
    }

    private static byte[] singleFramePayload(byte[] raw, int newline, int headerEnd, long compressedLength) {
        if (compressedLength >= 0) {
            if (compressedLength > raw.length - 1L) {
                return null;
            }
            int length = (int) compressedLength;
            if (length == 0) {
                return new byte[0];
            }
            return Arrays.copyOfRange(raw, raw.length - length, raw.length);
        }
        int start = newline >= 0 ? newline + 1 : headerEnd;
        if (start >= raw.length) {
            return new byte[0];
        }
        return Arrays.copyOfRange(raw, start, raw.length);
    }

    private static int printableHeaderEnd(byte[] raw) {
        int i = 1;
        while (i < raw.length && raw[i] >= 0x20 && raw[i] <= 0x7E) {
            i++;
        }
        return i;
    }

    private static Map<String, String> parseAttributes(byte[] raw, int from, int to) {
        Map<String, String> attributes = new LinkedHashMap<>();
        if (from >= to) {
            return attributes;
        }
        String header = new String(raw, from, to - from, StandardCharsets.UTF_8);
        for (String token : header.split("\\|", -1)) {
            String trimmed = token.strip();
            int equals = trimmed.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            String key = trimmed.substring(0, equals).strip().toLowerCase(Locale.ROOT);
            String value = trimmed.substring(equals + 1).strip();
            if (!key.isEmpty()) {
                attributes.putIfAbsent(key, value);
            }
        }
        return attributes;
    }

    private static boolean isPlausibleHeader(Map<String, String> attributes) {
        Integer totalFrames = parsePositiveInt(attr(attributes, "n", "total", "count"));
        if (totalFrames == null || totalFrames > MAX_TOTAL_FRAMES) {
            return false;
        }
        if (PayloadType.fromToken(attr(attributes, "t", "type")) == null) {
            return false;
        }
        String compressedLength = attr(attributes, "z", "zlen");
        if (compressedLength != null && !compressedLength.isBlank()
                && parseNonNegativeLong(compressedLength, -1) < 0) {
            return false;
        }
        String originalLength = attr(attributes, "r", "rlen", "raw");
        return originalLength == null || originalLength.isBlank()
                || parseNonNegativeLong(originalLength, -1) >= 0;
    }

    private static Long parseLeadingLong(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        int end = 0;
        while (end < trimmed.length() && Character.isDigit(trimmed.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return null;
        }
        try {
            return Long.parseLong(trimmed.substring(0, end));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String attr(Map<String, String> attributes, String... names) {
        for (String name : names) {
            String value = attributes.get(name);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static Integer parsePositiveInt(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(value.strip());
            return parsed >= 1 ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long parseNonNegativeLong(String value, long fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            long parsed = Long.parseLong(value.strip());
            return parsed >= 0 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean parseBoolean(String value, boolean fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "1", "true", "yes", "y", "on" -> true;
            case "0", "false", "no", "n", "off" -> false;
            default -> fallback;
        };
    }

    private static int indexOf(byte[] raw, byte target, int from) {
        for (int i = Math.max(0, from); i < raw.length; i++) {
            if (raw[i] == target) {
                return i;
            }
        }
        return -1;
    }

    private static Integer parseAsciiInt(byte[] raw, int from, int to) {
        if (from >= to) {
            return null;
        }
        long value = 0;
        for (int i = from; i < to; i++) {
            byte b = raw[i];
            if (b < '0' || b > '9') {
                return null;
            }
            value = value * 10 + (b - '0');
            if (value > Integer.MAX_VALUE) {
                return null;
            }
        }
        return (int) value;
    }
}

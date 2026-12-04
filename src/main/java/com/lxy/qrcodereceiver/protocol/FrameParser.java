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
 * 发送端 META 采用每行一个 key=value 的简写头，压缩数据紧随其后：
 * <pre>
 * M
 * t=t
 * c=z
 * r=3
 * z=12
 * n=1
 * e=u
 * &lt;zstd 压缩数据&gt;
 * </pre>
 *
 * 同时兼容用 | 分隔的 META 头。数据帧为 D|序号|总帧数|载荷。
 */
public final class FrameParser {
    public static final int MAX_TOTAL_FRAMES = 65_535;

    private static final byte META_PREFIX = (byte) 'M';
    private static final byte DATA_PREFIX = (byte) 'D';
    private static final byte UNIT_SEPARATOR = 0x1F;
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
        int lineHeaderStart = lineHeaderStart(raw);
        Map<String, String> attributes;
        int payloadStart;

        if (lineHeaderStart > 0) {
            AttributeScan scan = scanLineAttributes(raw, lineHeaderStart, raw.length);
            attributes = scan.attributes();
            payloadStart = scan.headerEnd();
        } else {
            int newline = indexOf(raw, (byte) '\n', 1, Math.min(raw.length, HEADER_SCAN_LIMIT));
            int headerEnd = newline >= 0 ? newline : printableHeaderEnd(raw);
            attributes = parsePipeAttributes(raw, 1, Math.max(1, headerEnd));
            payloadStart = newline >= 0 ? newline + 1 : headerEnd;
        }

        Integer previewTotal = parsePositiveInt(attr(attributes, "n", "total", "count"));
        Long previewZ = parseLeadingLong(attr(attributes, "z", "zlen"));
        if ((previewTotal == null || previewTotal == 1)
                && previewZ != null && previewZ >= 0 && previewZ <= raw.length - 2L) {
            int candidateStart = raw.length - previewZ.intValue();
            if (candidateStart >= 2) {
                if (lineHeaderStart > 0) {
                    AttributeScan trimmed = scanLineAttributes(raw, lineHeaderStart, candidateStart);
                    if (isPlausibleHeader(trimmed.attributes())) {
                        attributes = trimmed.attributes();
                        payloadStart = trimmed.headerEnd();
                    }
                } else {
                    Map<String, String> trimmed = parsePipeAttributes(raw, 1, candidateStart);
                    if (isPlausibleHeader(trimmed)) {
                        attributes = trimmed;
                        payloadStart = candidateStart;
                    }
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
        boolean zstd = parseCompression(attr(attributes, "zstd", "compressed", "c"));

        Charset charset;
        try {
            charset = resolveCharset(attr(attributes, "enc", "encoding", "charset", "e"));
        } catch (RuntimeException e) {
            return new InvalidFrame("不支持的文本编码");
        }

        byte[] payload;
        if (totalFrames == 1) {
            payload = singleFramePayload(raw, payloadStart, compressedLength);
            if (payload == null) {
                return new InvalidFrame("声明的压缩长度 z 超出帧长度");
            }
        } else {
            payload = new byte[0];
        }

        return new MetaFrame(type, zstd, originalLength, compressedLength, totalFrames,
                charset, attr(attributes, "name", "filename", "fn", "f"), payload,
                Map.copyOf(attributes));
    }

    private static Frame parseData(byte[] raw) {
        if (raw.length < 2 || raw[1] != '|') {
            return new InvalidFrame("数据帧格式错误");
        }
        int sequenceEnd = indexOf(raw, (byte) '|', 2, raw.length);
        if (sequenceEnd < 0) {
            return new InvalidFrame("数据帧缺少序号");
        }
        int totalEnd = -1;
        for (int i = sequenceEnd + 1; i < raw.length; i++) {
            if (raw[i] == '|' || raw[i] == '\n' || raw[i] == UNIT_SEPARATOR) {
                totalEnd = i;
                break;
            }
        }
        int totalTokenEnd = totalEnd < 0 ? raw.length : totalEnd;
        Integer sequence = parseAsciiInt(raw, 2, sequenceEnd);
        Integer total = parseAsciiInt(raw, sequenceEnd + 1, totalTokenEnd);
        if (sequence == null || total == null) {
            return new InvalidFrame("数据帧序号不是数字");
        }
        if (total < 1 || total > MAX_TOTAL_FRAMES) {
            return new InvalidFrame("数据帧总帧数无效");
        }
        if (sequence < 1 || sequence > total) {
            return new InvalidFrame("数据帧序号超出范围");
        }
        int payloadStart = totalEnd < 0 ? raw.length : totalEnd + 1;
        byte[] payload = Arrays.copyOfRange(raw, payloadStart, raw.length);
        return new DataFrame(sequence, total, payload);
    }

    private static int lineHeaderStart(byte[] raw) {
        if (raw.length >= 2 && raw[1] == '\n') {
            return 2;
        }
        if (raw.length >= 3 && raw[1] == '\r' && raw[2] == '\n') {
            return 3;
        }
        return -1;
    }

    private record AttributeScan(Map<String, String> attributes, int headerEnd) {
    }

    private static AttributeScan scanLineAttributes(byte[] raw, int from, int limit) {
        Map<String, String> attributes = new LinkedHashMap<>();
        int position = from;
        int end = Math.min(limit, raw.length);
        int scanEnd = Math.min(end, from + HEADER_SCAN_LIMIT);
        int headerEnd = from;

        while (position < scanEnd) {
            int lineStart = position;
            int newline = indexOf(raw, (byte) '\n', position, scanEnd);
            int lineEnd = newline >= 0 ? newline : scanEnd;
            int next = newline >= 0 ? newline + 1 : scanEnd;

            int start = lineStart;
            int stop = lineEnd;
            while (start < stop && isLinePadding(raw[start])) {
                start++;
            }
            while (stop > start && isLinePadding(raw[stop - 1])) {
                stop--;
            }
            if (start == stop) {
                headerEnd = next;
                break;
            }

            String line = new String(raw, start, stop - start, StandardCharsets.UTF_8);
            int equals = line.indexOf('=');
            if (equals <= 0) {
                headerEnd = lineStart;
                break;
            }
            String key = line.substring(0, equals).strip().toLowerCase(Locale.ROOT);
            String value = line.substring(equals + 1).strip();
            if (!key.isEmpty()) {
                attributes.putIfAbsent(key, value);
            }
            headerEnd = next;
            position = next;
        }
        return new AttributeScan(attributes, headerEnd);
    }

    private static boolean isLinePadding(byte value) {
        return value == ' ' || value == '\t' || value == '\r';
    }

    private static Map<String, String> parsePipeAttributes(byte[] raw, int from, int to) {
        Map<String, String> attributes = new LinkedHashMap<>();
        if (from >= to) {
            return attributes;
        }
        String header = new String(raw, from, to - from, StandardCharsets.UTF_8);
        for (String token : header.split("[|\\x1F]", -1)) {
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

    private static byte[] singleFramePayload(byte[] raw, int payloadStart, long compressedLength) {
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
        if (payloadStart >= raw.length) {
            return new byte[0];
        }
        return Arrays.copyOfRange(raw, payloadStart, raw.length);
    }

    private static int printableHeaderEnd(byte[] raw) {
        int i = 1;
        while (i < raw.length && raw[i] >= 0x20 && raw[i] <= 0x7E) {
            i++;
        }
        return i;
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

    private static boolean parseCompression(String value) {
        if (value == null || value.isBlank()) {
            return true;
        }
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "n", "no", "none", "0", "false", "off", "raw" -> false;
            default -> true;
        };
    }

    private static Charset resolveCharset(String value) {
        if (value == null || value.isBlank()) {
            return StandardCharsets.UTF_8;
        }
        return switch (value.strip().toLowerCase(Locale.ROOT)) {
            case "u", "utf", "utf8", "utf-8" -> StandardCharsets.UTF_8;
            case "g", "gbk", "gb2312", "gb18030" -> Charset.forName("GBK");
            case "a", "ascii", "us-ascii" -> StandardCharsets.US_ASCII;
            case "l", "latin1", "latin-1", "iso-8859-1" -> StandardCharsets.ISO_8859_1;
            default -> Charset.forName(value.strip());
        };
    }

    private static int indexOf(byte[] raw, byte target, int from, int to) {
        int limit = Math.min(to, raw.length);
        for (int i = Math.max(0, from); i < limit; i++) {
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

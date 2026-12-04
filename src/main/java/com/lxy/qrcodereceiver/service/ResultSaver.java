package com.lxy.qrcodereceiver.service;

import com.lxy.qrcodereceiver.core.RestoredPayload;
import com.lxy.qrcodereceiver.logging.ReceiverLog;
import com.lxy.qrcodereceiver.platform.Platform;
import com.lxy.qrcodereceiver.protocol.PayloadType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;

public final class ResultSaver {
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT);

    /** Windows 保留设备名，大小写不敏感，带扩展名同样无效（如 CON.txt）。 */
    private static final Set<String> WINDOWS_RESERVED = Set.of(
            "CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private final Path outputDir;

    public ResultSaver(Path outputDir) throws IOException {
        this.outputDir = outputDir.toAbsolutePath().normalize();
        Files.createDirectories(this.outputDir);
    }

    public Path outputDir() {
        return outputDir;
    }

    public Path save(RestoredPayload payload) throws IOException {
        String name = fileName(payload);
        Path target = unique(outputDir.resolve(name));
        Files.write(target, payload.data());
        ReceiverLog.info("写入文件: " + target + " (" + payload.type() + ", "
                + payload.data().length + " 字节)");
        if (payload.type() == PayloadType.FILE) {
            if (payload.fileName() == null || payload.fileName().isBlank()) {
                ReceiverLog.warn("META 未提供文件名，已使用 " + target.getFileName());
            } else {
                String sanitized = sanitize(payload.fileName());
                if (!sanitized.equals(payload.fileName())) {
                    ReceiverLog.warn("文件名已清理: \"" + payload.fileName()
                            + "\" -> \"" + target.getFileName() + "\"");
                }
            }
        }
        return target;
    }

    private static String fileName(RestoredPayload payload) {
        String stamp = LocalDateTime.now().format(STAMP);
        if (payload.type() == PayloadType.TEXT) {
            return "received-" + stamp + ".txt";
        }
        String raw = payload.fileName();
        if (raw == null || raw.isBlank()) {
            return "received-" + stamp + ".bin";
        }
        String sanitized = sanitize(raw);
        return sanitized.isEmpty() ? "received-" + stamp + ".bin" : sanitized;
    }

    static String sanitize(String raw) {
        return sanitize(raw, Platform.isWindows());
    }

    static String sanitize(String raw, boolean windows) {
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]", "_").strip();
        if (name.equals(".") || name.equals("..")) {
            return "";
        }
        if (windows) {
            name = fixWindowsName(name);
            if (name.isEmpty()) {
                return "";
            }
        }
        if (name.length() > 200) {
            int dot = name.lastIndexOf('.');
            String extension = dot > 0 && name.length() - dot <= 16 ? name.substring(dot) : "";
            name = name.substring(0, 200 - extension.length()) + extension;
        }
        return name;
    }

    /**
     * Windows 特有的文件名限制：结尾的点和空格会被系统静默丢弃；
     * CON / NUL / COM1 等设备名不能作为文件名（包括 CON.txt 这种带扩展名的形式）。
     */
    private static String fixWindowsName(String name) {
        String trimmed = name;
        while (!trimmed.isEmpty()
                && (trimmed.endsWith(".") || trimmed.endsWith(" "))) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        int dot = trimmed.indexOf('.');
        String base = (dot >= 0 ? trimmed.substring(0, dot) : trimmed).toUpperCase(Locale.ROOT);
        if (WINDOWS_RESERVED.contains(base)) {
            return "_" + trimmed;
        }
        return trimmed;
    }

    private static Path unique(Path target) {
        if (!Files.exists(target)) {
            return target;
        }
        String name = target.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            Path candidate = target.resolveSibling(base + "-" + i + extension);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return target.resolveSibling(base + "-" + System.currentTimeMillis() + extension);
    }
}

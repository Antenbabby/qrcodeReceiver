package com.lxy.qrcodereceiver.logging;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 轻量日志：同时写控制台、界面日志页和输出目录下的 qr-receiver.log。
 */
public final class ReceiverLog {
    public interface Sink {
        void append(String line);
    }

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);
    private static final List<Sink> SINKS = new CopyOnWriteArrayList<>();
    private static BufferedWriter fileWriter;

    private ReceiverLog() {
    }

    public static synchronized void useFile(Path logFile) {
        closeFile();
        try {
            Path absolute = logFile.toAbsolutePath().normalize();
            Path parent = absolute.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            fileWriter = Files.newBufferedWriter(absolute, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            info("日志文件: " + absolute);
        } catch (IOException e) {
            System.err.println("无法创建日志文件 " + logFile + ": " + e.getMessage());
        }
    }

    public static void addSink(Sink sink) {
        SINKS.add(sink);
    }

    public static void removeSink(Sink sink) {
        SINKS.remove(sink);
    }

    public static synchronized void info(String message) {
        emit("INFO", message);
    }

    public static synchronized void warn(String message) {
        emit("WARN", message);
    }

    public static synchronized void error(String message) {
        emit("ERROR", message);
    }

    public static synchronized void close() {
        closeFile();
    }

    private static void emit(String level, String message) {
        String line = TIME.format(LocalDateTime.now()) + " [" + level + "] " + message;
        if ("ERROR".equals(level)) {
            System.err.println(line);
        } else {
            System.out.println(line);
        }
        writeToFile(line);
        for (Sink sink : SINKS) {
            try {
                sink.append(line);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static void writeToFile(String line) {
        if (fileWriter == null) {
            return;
        }
        try {
            fileWriter.write(line);
            fileWriter.newLine();
            fileWriter.flush();
        } catch (IOException ignored) {
        }
    }

    private static void closeFile() {
        if (fileWriter == null) {
            return;
        }
        try {
            fileWriter.flush();
            fileWriter.close();
        } catch (IOException ignored) {
        }
        fileWriter = null;
    }
}

package com.lxy.qrcodereceiver.service;

import com.lxy.qrcodereceiver.capture.QrScanner;
import com.lxy.qrcodereceiver.capture.ScreenGrabber;
import com.lxy.qrcodereceiver.platform.Platform;
import com.lxy.qrcodereceiver.protocol.DataFrame;
import com.lxy.qrcodereceiver.protocol.Frame;
import com.lxy.qrcodereceiver.protocol.FrameParser;
import com.lxy.qrcodereceiver.protocol.MetaFrame;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 截一张当前屏幕并报告“程序实际看到了什么”，用于排查扫码失败。
 */
public final class Diagnostics {
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT);

    public record Report(String summary, List<Path> captures) {
    }

    private Diagnostics() {
    }

    public static Report capture(ScreenGrabber grabber, QrScanner scanner, Path outputDir)
            throws IOException {
        Files.createDirectories(outputDir);
        String stamp = LocalDateTime.now().format(STAMP);
        List<BufferedImage> images = grabber.capture();
        List<Path> captures = new ArrayList<>();
        StringBuilder summary = new StringBuilder();
        boolean blankSeen = false;

        for (int i = 0; i < images.size(); i++) {
            BufferedImage image = images.get(i);
            Path file = outputDir.resolve("diagnostic-" + stamp + "-screen" + i + ".png");
            ImageIO.write(image, "png", file.toFile());
            captures.add(file);

            summary.append("屏幕 ").append(i).append(": ")
                    .append(image.getWidth()).append("x").append(image.getHeight());
            if (ScreenGrabber.isLikelyBlank(image)) {
                blankSeen = true;
                summary.append("，全黑（没有取到画面）\n");
                continue;
            }
            summary.append("，截屏正常\n");

            List<byte[]> frames = scanner.scan(image);
            summary.append("  识别到二维码: ").append(frames.size()).append(" 个\n");
            for (byte[] frame : frames) {
                Frame parsed = FrameParser.parse(frame);
                if (parsed instanceof MetaFrame meta) {
                    summary.append("  - META: type=").append(meta.type())
                            .append(" n=").append(meta.totalFrames())
                            .append(" z=").append(meta.compressedLength())
                            .append(" r=").append(meta.originalLength())
                            .append("\n");
                } else if (parsed instanceof DataFrame data) {
                    summary.append("  - DATA: ").append(data.sequence()).append("/")
                            .append(data.total()).append("，payload=")
                            .append(data.payload().length).append(" 字节\n");
                } else {
                    String preview = new String(frame, 0, Math.min(frame.length, 48),
                            StandardCharsets.ISO_8859_1).replaceAll("\\p{Cntrl}", ".");
                    summary.append("  - 非协议二维码: ").append(frame.length)
                            .append(" 字节，预览=\"").append(preview).append("\"\n");
                }
            }
        }

        if (captures.isEmpty()) {
            summary.append("没有可用的屏幕。\n");
        } else {
            summary.append("截图已保存: ").append(captures.get(0));
            if (captures.size() > 1) {
                summary.append(" 等 ").append(captures.size()).append(" 张");
            }
            summary.append('\n');
        }
        summary.append("若二维码数为 0，请确认二维码完整显示在当前桌面且尽量放大；")
                .append("反色二维码已自动尝试。\n");
        if (blankSeen) {
            summary.append("全黑排查: ").append(Platform.screenCaptureHint()).append('\n');
        }
        return new Report(summary.toString(), List.copyOf(captures));
    }
}

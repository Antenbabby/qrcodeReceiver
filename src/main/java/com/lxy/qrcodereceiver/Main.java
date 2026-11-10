package com.lxy.qrcodereceiver;

import com.lxy.qrcodereceiver.capture.QrScanner;
import com.lxy.qrcodereceiver.capture.ScreenGrabber;
import com.lxy.qrcodereceiver.cli.Options;
import com.lxy.qrcodereceiver.core.QrTransferSession;
import com.lxy.qrcodereceiver.core.QrTransferSession.FeedResult;
import com.lxy.qrcodereceiver.core.RestoredPayload;
import com.lxy.qrcodereceiver.protocol.FrameParser;
import com.lxy.qrcodereceiver.protocol.PayloadType;
import com.lxy.qrcodereceiver.service.ResultSaver;
import com.lxy.qrcodereceiver.ui.ReceiverWindow;

import javax.imageio.ImageIO;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.AWTException;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        Options options;
        try {
            options = Options.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println();
            System.err.println(Options.usage());
            System.exit(1);
            return;
        }
        if (options.help()) {
            out.println(Options.usage());
            return;
        }
        if (!options.images().isEmpty()) {
            System.exit(runImages(options, out));
        }
        if (options.once()) {
            System.exit(runOnce(options, out));
        }
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("当前环境没有图形界面，请使用 --once 或 --image。");
            System.exit(1);
        }
        SwingUtilities.invokeLater(() -> {
            try {
                new ReceiverWindow(options).setVisible(true);
            } catch (Exception e) {
                System.err.println("启动失败: " + e.getMessage());
                e.printStackTrace();
                JOptionPane.showMessageDialog(null, "启动失败: " + e.getMessage(),
                        "QR 接收端", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    private static int runImages(Options options, PrintStream out) {
        List<BufferedImage> images = new ArrayList<>();
        for (Path imagePath : options.images()) {
            try {
                BufferedImage image = ImageIO.read(imagePath.toFile());
                if (image == null) {
                    System.err.println("不是可识别的图片: " + imagePath);
                } else {
                    images.add(image);
                }
            } catch (IOException e) {
                System.err.println("读取图片失败: " + imagePath + " (" + e.getMessage() + ")");
            }
        }
        if (images.isEmpty()) {
            return 1;
        }
        return finish(images, options, out);
    }

    private static int runOnce(Options options, PrintStream out) {
        List<BufferedImage> images;
        try {
            images = new ScreenGrabber(options.region()).capture();
        } catch (AWTException | SecurityException e) {
            System.err.println("无法截屏: " + e.getMessage());
            System.err.println("macOS 请到“系统设置 → 隐私与安全性 → 屏幕录制”为终端 / Java 授权。");
            return 1;
        }
        return finish(images, options, out);
    }

    private static int finish(List<BufferedImage> images, Options options, PrintStream out) {
        ResultSaver saver;
        try {
            saver = new ResultSaver(options.outputDir());
        } catch (IOException e) {
            System.err.println("无法创建输出目录: " + e.getMessage());
            return 1;
        }

        QrScanner scanner = new QrScanner();
        QrTransferSession session = new QrTransferSession();
        int framesSeen = 0;
        for (BufferedImage image : images) {
            for (byte[] frame : scanner.scan(image)) {
                if (!FrameParser.hasFramePrefix(frame)) {
                    continue;
                }
                framesSeen++;
                FeedResult result = session.accept(frame);
                switch (result.status()) {
                    case IGNORED -> {
                    }
                    case PROGRESS -> out.println("进度: " + result.receivedFrames() + "/"
                            + result.totalFrames() + " - " + result.message());
                    case ERROR -> System.err.println("错误: " + result.message());
                    case COMPLETE -> {
                        return saveAndPrint(result.payload(), saver, out);
                    }
                }
            }
        }
        System.err.println(framesSeen == 0
                ? "未找到二维码"
                : "未收到完整数据，请补充其余帧后重试");
        return 2;
    }

    private static int saveAndPrint(RestoredPayload payload, ResultSaver saver, PrintStream out) {
        Path saved;
        try {
            saved = saver.save(payload);
        } catch (IOException e) {
            System.err.println("保存失败: " + e.getMessage());
            return 1;
        }
        out.println("接收完成: " + (payload.type() == PayloadType.TEXT ? "文本" : "文件")
                + "，原始长度 " + payload.data().length + " 字节");
        if (payload.type() == PayloadType.TEXT) {
            out.println("----- 内容 -----");
            out.print(payload.text());
            if (!payload.text().endsWith("\n")) {
                out.println();
            }
            out.println("----------------");
        } else if (payload.fileName() != null) {
            out.println("文件名: " + payload.fileName());
        }
        out.println("已保存: " + saved);
        return 0;
    }
}

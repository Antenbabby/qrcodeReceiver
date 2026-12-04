package com.lxy.qrcodereceiver.cli;

import com.lxy.qrcodereceiver.capture.ScreenGrabber;
import com.lxy.qrcodereceiver.platform.Platform;

import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public record Options(
        Path outputDir,
        long intervalMs,
        Rectangle region,
        boolean once,
        List<Path> images,
        boolean hotkeys,
        boolean help,
        ScreenGrabber.Mode capture) {

    private static final long DEFAULT_INTERVAL_MS = 300;

    public static Options parse(String[] args) {
        Path outputDir = Platform.downloadsDirectory();
        long intervalMs = DEFAULT_INTERVAL_MS;
        Rectangle region = null;
        boolean once = false;
        boolean hotkeys = true;
        boolean help = false;
        ScreenGrabber.Mode capture = ScreenGrabber.Mode.AUTO;
        List<Path> images = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "-h", "--help" -> help = true;
                case "--once" -> once = true;
                case "--no-hotkey" -> hotkeys = false;
                case "--capture" -> capture = parseCapture(requireValue(args, ++i, "--capture"));
                case "--out" -> outputDir = Path.of(requireValue(args, ++i, "--out"));
                case "--interval" -> intervalMs = parseInterval(requireValue(args, ++i, "--interval"));
                case "--region" -> region = parseRegion(requireValue(args, ++i, "--region"));
                case "--image" -> images.add(Path.of(requireValue(args, ++i, "--image")));
                default -> {
                    if (arg.startsWith("--capture=")) {
                        capture = parseCapture(requireValue(arg.substring("--capture=".length()), "--capture"));
                    } else if (arg.startsWith("--out=")) {
                        outputDir = Path.of(requireValue(arg.substring("--out=".length()), "--out"));
                    } else if (arg.startsWith("--interval=")) {
                        intervalMs = parseInterval(requireValue(arg.substring("--interval=".length()), "--interval"));
                    } else if (arg.startsWith("--region=")) {
                        region = parseRegion(requireValue(arg.substring("--region=".length()), "--region"));
                    } else if (arg.startsWith("--image=")) {
                        images.add(Path.of(requireValue(arg.substring("--image=".length()), "--image")));
                    } else {
                        throw new IllegalArgumentException("未知参数: " + arg);
                    }
                }
            }
        }
        return new Options(outputDir, intervalMs, region, once, List.copyOf(images), hotkeys, help, capture);
    }

    public static String usage() {
        return """
                QR 接收端 - 录屏识别分片二维码并还原数据

                用法:
                  java -jar qrcode-receiver.jar [选项]

                选项:
                  --out <目录>        输出目录（默认: 系统下载目录）
                  --interval <毫秒>   连续扫码间隔（默认: 300，最小 100）
                  --region <x,y,w,h>  只扫描指定屏幕区域（Windows 原生截屏按物理像素）
                  --once              只截屏一次后退出（不启动界面与快捷键）
                  --image <文件>      从图片文件解码，可重复指定；指定后不启动界面
                  --capture <模式>    auto / robot / native，默认 auto
                                      Windows 默认 native：GDI 物理像素，显示缩放不为 100% 时更清晰
                  --no-hotkey         不注册全局快捷键
                  -h, --help          显示帮助

                快捷键:
                  Ctrl+Alt+Q  开始 / 停止连续扫码
                  Ctrl+Alt+R  立即扫描一次
                  Esc         停止连续扫码
                """;
    }

    private static ScreenGrabber.Mode parseCapture(String value) {
        try {
            return ScreenGrabber.Mode.parse(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("--capture 只支持 auto / robot / native: " + value);
        }
    }

    private static String requireValue(String[] args, int index, String option) {
        if (index >= args.length) {
            throw new IllegalArgumentException(option + " 缺少参数值");
        }
        return requireValue(args[index], option);
    }

    private static String requireValue(String value, String option) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(option + " 缺少参数值");
        }
        return value;
    }

    private static long parseInterval(String value) {
        try {
            long parsed = Long.parseLong(value.strip());
            if (parsed < 100 || parsed > 60_000) {
                throw new IllegalArgumentException("--interval 必须在 100 到 60000 毫秒之间");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--interval 不是有效数字: " + value);
        }
    }

    private static Rectangle parseRegion(String value) {
        String[] parts = value.split(",");
        if (parts.length != 4) {
            throw new IllegalArgumentException("--region 格式应为 x,y,w,h");
        }
        try {
            int x = Integer.parseInt(parts[0].strip());
            int y = Integer.parseInt(parts[1].strip());
            int width = Integer.parseInt(parts[2].strip());
            int height = Integer.parseInt(parts[3].strip());
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("--region 的宽高必须大于 0");
            }
            return new Rectangle(x, y, width, height);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("--region 包含无效数字: " + value);
        }
    }
}

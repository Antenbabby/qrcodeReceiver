package com.lxy.qrcodereceiver.capture;

import com.lxy.qrcodereceiver.logging.ReceiverLog;
import com.lxy.qrcodereceiver.platform.Platform;

import java.awt.AWTException;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * 截屏入口：按平台与模式选择实现，并在原生截屏不可用时自动退回 Java Robot。
 *
 * <ul>
 *   <li>Windows：默认走 GDI 原生截屏，得到物理像素（显示缩放 125% 时不再降采样）；</li>
 *   <li>macOS / Linux：使用 java.awt.Robot，行为与改造前一致；</li>
 *   <li>原生截屏抛错或持续全黑（锁屏、远程会话、驱动异常）时自动降级，并在日志里说明。</li>
 * </ul>
 */
public final class ScreenGrabber {

    public enum Mode {
        /** 按平台自动选择，Windows 优先原生。 */
        AUTO,
        /** 强制使用 java.awt.Robot。 */
        ROBOT,
        /** 强制使用平台原生实现（目前仅 Windows），不可用时回退。 */
        NATIVE;

        public static Mode parse(String value) {
            if (value == null || value.isBlank()) {
                return AUTO;
            }
            return switch (value.strip().toLowerCase()) {
                case "auto" -> AUTO;
                case "robot", "java" -> ROBOT;
                case "native", "gdi" -> NATIVE;
                default -> throw new IllegalArgumentException("--capture 只支持 auto / robot / native: " + value);
            };
        }
    }

    private final Rectangle region;
    private final Mode mode;
    private ScreenCapture capture;
    private boolean fallbackAllowed;
    private boolean degraded;

    public ScreenGrabber(Rectangle region) throws AWTException {
        this(region, Mode.AUTO);
    }

    public ScreenGrabber(Rectangle region, Mode mode) throws AWTException {
        this.region = region;
        this.mode = mode == null ? Mode.AUTO : mode;
        this.capture = createCapture();
        this.fallbackAllowed = this.capture.nativePixels();
    }

    private ScreenCapture createCapture() throws AWTException {
        if (mode != Mode.ROBOT && Platform.isWindows()) {
            try {
                return WindowsScreenCapture.create(region);
            } catch (RuntimeException | LinkageError e) {
                if (mode == Mode.NATIVE) {
                    throw new AWTException("Windows 原生截屏不可用: " + e.getMessage());
                }
                ReceiverLog.warn("Windows 原生截屏不可用（" + describeError(e)
                        + "），已回退到 Java Robot 截屏。");
            }
        } else if (mode == Mode.NATIVE) {
            ReceiverLog.warn("当前平台 " + Platform.displayName()
                    + " 没有原生截屏实现，已改用 Java Robot 截屏。");
        }
        return new RobotScreenCapture(region);
    }

    public synchronized List<BufferedImage> capture() {
        List<BufferedImage> images;
        try {
            images = capture.capture();
        } catch (RuntimeException | LinkageError e) {
            if (!fallbackAllowed) {
                throw e;
            }
            degrade("原生截屏失败（" + describeError(e) + "）");
            images = capture.capture();
        }
        if (fallbackAllowed && allBlank(images)) {
            // 锁屏、远程会话、受保护内容等场景下 GDI 可能只给黑图，
            // 换 Robot 再试一次；若 Robot 也全黑则保留原结果，交给上层提示。
            List<BufferedImage> robotImages = degradeAndCapture("原生截屏结果为全黑");
            if (!allBlank(robotImages)) {
                images = robotImages;
            }
        }
        return images;
    }

    private List<BufferedImage> degradeAndCapture(String reason) {
        ScreenCapture previous = capture;
        try {
            degrade(reason);
            return capture.capture();
        } catch (RuntimeException | LinkageError e) {
            capture = previous;
            return List.of();
        }
    }

    private void degrade(String reason) {
        if (degraded) {
            return;
        }
        degraded = true;
        fallbackAllowed = false;
        try {
            capture = new RobotScreenCapture(region);
            ReceiverLog.warn(reason + "，已切换到 Java Robot 截屏（逻辑像素，显示缩放较高时识别率会下降）。");
        } catch (AWTException e) {
            ReceiverLog.error("切换到 Java Robot 截屏失败: " + e.getMessage());
        }
    }

    public int screenCount() {
        return capture.screenCount();
    }

    /**
     * 当前实际使用的截屏实现，用于启动日志与界面提示。
     */
    public String describe() {
        return capture.describe();
    }

    public boolean nativePixels() {
        return capture.nativePixels() && !degraded;
    }

    public Mode mode() {
        return mode;
    }

    private static boolean allBlank(List<BufferedImage> images) {
        if (images.isEmpty()) {
            return true;
        }
        for (BufferedImage image : images) {
            if (!isLikelyBlank(image)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 截图尺寸摘要，例如 {@code 2560x1440} 或 {@code 2560x1440 + 1920x1080}。
     * 显示缩放较高时，逻辑分辨率与物理分辨率的差别能一眼看出来。
     */
    public static String summarizeSizes(List<BufferedImage> images) {
        StringBuilder builder = new StringBuilder();
        for (BufferedImage image : images) {
            if (builder.length() > 0) {
                builder.append(" + ");
            }
            builder.append(image.getWidth()).append('x').append(image.getHeight());
        }
        return builder.toString();
    }

    /**
     * 截屏拿不到内容时（macOS 未授予录屏权限、Windows 锁屏 / 受保护内容），
     * Robot 与 GDI 都不会报错，而是返回全黑图片。抽样检查亮度识别这种静默失败。
     */
    public static boolean isLikelyBlank(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (width == 0 || height == 0) {
            return true;
        }
        int step = Math.max(1, Math.min(width, height) / 64);
        int[] row = new int[width];
        for (int y = 0; y < height; y += step) {
            image.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x += step) {
                int rgb = row[x];
                int luminance = (((rgb >> 16) & 0xFF) * 306 + ((rgb >> 8) & 0xFF) * 601
                        + (rgb & 0xFF) * 117) >> 10;
                if (luminance > 8) {
                    return false;
                }
            }
        }
        return true;
    }

    private static String describeError(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            return error.getClass().getSimpleName();
        }
        return error.getClass().getSimpleName() + ": " + message;
    }
}

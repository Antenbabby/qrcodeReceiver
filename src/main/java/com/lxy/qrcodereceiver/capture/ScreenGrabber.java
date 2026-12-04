package com.lxy.qrcodereceiver.capture;

import java.awt.AWTException;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

public final class ScreenGrabber {
    private final List<Robot> robots = new ArrayList<>();
    private final List<Rectangle> bounds = new ArrayList<>();

    public ScreenGrabber(Rectangle region) throws AWTException {
        if (region != null) {
            robots.add(new Robot());
            bounds.add(region);
            return;
        }
        GraphicsEnvironment environment = GraphicsEnvironment.getLocalGraphicsEnvironment();
        for (GraphicsDevice device : environment.getScreenDevices()) {
            Rectangle deviceBounds = device.getDefaultConfiguration().getBounds();
            robots.add(new Robot(device));
            bounds.add(deviceBounds);
        }
    }

    public synchronized List<BufferedImage> capture() {
        List<BufferedImage> images = new ArrayList<>(robots.size());
        for (int i = 0; i < robots.size(); i++) {
            images.add(robots.get(i).createScreenCapture(bounds.get(i)));
        }
        return images;
    }

    public int screenCount() {
        return robots.size();
    }

    /**
     * macOS 未授予录屏权限时，Robot 不会报错，而是返回全黑图片。
     * 抽样检查亮度，识别这种静默失败。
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
}

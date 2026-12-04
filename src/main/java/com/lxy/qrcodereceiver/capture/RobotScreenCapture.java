package com.lxy.qrcodereceiver.capture;

import java.awt.AWTException;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * 基于 java.awt.Robot 的通用截屏实现，macOS / Linux 默认使用它。
 * 在 Windows 上它的像素尺寸跟随 Java 的 UI 缩放：显示缩放 125% 时
 * 2560x1440 的屏幕只会得到 2048x1152 的截图。
 */
final class RobotScreenCapture implements ScreenCapture {
    private final List<Robot> robots = new ArrayList<>();
    private final List<Rectangle> bounds = new ArrayList<>();
    private final Rectangle region;

    RobotScreenCapture(Rectangle region) throws AWTException {
        this.region = region;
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

    @Override
    public synchronized List<BufferedImage> capture() {
        List<BufferedImage> images = new ArrayList<>(robots.size());
        for (int i = 0; i < robots.size(); i++) {
            images.add(robots.get(i).createScreenCapture(bounds.get(i)));
        }
        return images;
    }

    @Override
    public int screenCount() {
        return robots.size();
    }

    @Override
    public String describe() {
        if (region != null) {
            return "Java Robot 截屏（区域 " + region.width + "x" + region.height + "，逻辑像素）";
        }
        return "Java Robot 截屏（" + robots.size() + " 个屏幕，逻辑像素）";
    }
}

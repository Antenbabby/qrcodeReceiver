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
}

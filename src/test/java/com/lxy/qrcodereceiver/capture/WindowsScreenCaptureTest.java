package com.lxy.qrcodereceiver.capture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class WindowsScreenCaptureTest {

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void autoModeUsesNativePixelsOnWindows() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        ScreenGrabber grabber = new ScreenGrabber(null, ScreenGrabber.Mode.AUTO);

        assertTrue(grabber.nativePixels(), "Windows 下 auto 模式应使用 GDI 原生截屏");
        assertTrue(grabber.describe().contains("原生截屏"), grabber.describe());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void capturesPhysicalPixelsOfEveryMonitor() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        ScreenGrabber grabber = new ScreenGrabber(null, ScreenGrabber.Mode.NATIVE);
        List<BufferedImage> images = grabber.capture();

        assertFalse(images.isEmpty());
        assertTrue(images.size() >= 1);
        for (BufferedImage image : images) {
            assertTrue(image.getWidth() > 0 && image.getHeight() > 0);
        }
        assertEquals(images.size(), grabber.screenCount());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void regionCaptureReturnsExactlyThatSize() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        ScreenGrabber grabber = new ScreenGrabber(new java.awt.Rectangle(0, 0, 320, 200),
                ScreenGrabber.Mode.NATIVE);
        List<BufferedImage> images = grabber.capture();

        assertEquals(1, images.size());
        assertEquals(320, images.get(0).getWidth());
        assertEquals(200, images.get(0).getHeight());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void robotModeStillWorksAsFallback() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());

        ScreenGrabber grabber = new ScreenGrabber(null, ScreenGrabber.Mode.ROBOT);

        assertFalse(grabber.nativePixels());
        assertFalse(grabber.capture().isEmpty());
        assertTrue(grabber.describe().contains("Robot"), grabber.describe());
    }
}

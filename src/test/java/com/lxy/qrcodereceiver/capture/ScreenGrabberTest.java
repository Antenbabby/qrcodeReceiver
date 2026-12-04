package com.lxy.qrcodereceiver.capture;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScreenGrabberTest {

    @Test
    void detectsFullyBlackCapture() {
        BufferedImage black = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);

        assertTrue(ScreenGrabber.isLikelyBlank(black));
    }

    @Test
    void acceptsImageWithContent() {
        BufferedImage image = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
        for (int y = 80; y < 120; y++) {
            for (int x = 120; x < 180; x++) {
                image.setRGB(x, y, 0xFFFFFFFF);
            }
        }

        assertFalse(ScreenGrabber.isLikelyBlank(image));
    }

    @Test
    void treatsEmptyImageAsBlank() {
        BufferedImage empty = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);

        assertTrue(ScreenGrabber.isLikelyBlank(empty));
    }

    @Test
    void parsesCaptureModes() {
        assertEquals(ScreenGrabber.Mode.AUTO, ScreenGrabber.Mode.parse("auto"));
        assertEquals(ScreenGrabber.Mode.ROBOT, ScreenGrabber.Mode.parse("ROBOT"));
        assertEquals(ScreenGrabber.Mode.NATIVE, ScreenGrabber.Mode.parse(" native "));
        assertEquals(ScreenGrabber.Mode.AUTO, ScreenGrabber.Mode.parse(null));
        assertThrows(IllegalArgumentException.class, () -> ScreenGrabber.Mode.parse("magic"));
    }

    @Test
    void summarizesCaptureSizes() {
        List<BufferedImage> images = List.of(
                new BufferedImage(2560, 1440, BufferedImage.TYPE_INT_RGB),
                new BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB));

        assertEquals("2560x1440 + 1920x1080", ScreenGrabber.summarizeSizes(images));
        assertEquals("", ScreenGrabber.summarizeSizes(List.of()));
    }
}

package com.lxy.qrcodereceiver.capture;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertFalse;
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
}

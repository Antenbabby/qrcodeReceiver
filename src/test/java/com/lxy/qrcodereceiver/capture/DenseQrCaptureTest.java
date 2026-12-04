package com.lxy.qrcodereceiver.capture;

import com.lxy.qrcodereceiver.core.QrTransferSession;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 真实发送端的密集二维码（版本高、模块小）回环测试。
 * 高 DPI 场景下程序拿到的是物理像素截图，二维码会比发送端显示的更大，
 * 这里用一张放大后的模拟截图锁住“0.8 倍重试”这条路径。
 */
class DenseQrCaptureTest {

    @Test
    void decodesProvidedDenseQrCode() throws Exception {
        List<byte[]> frames = new QrScanner().scan(loadDenseQr());

        assertFalse(frames.isEmpty(), "应识别出密集二维码");
        QrTransferSession session = new QrTransferSession();
        QrTransferSession.FeedResult result = session.accept(frames.get(0));

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertEquals("helloworld", result.payload().text());
    }

    @Test
    void decodesDenseQrFromHighDpiScreenCapture() throws Exception {
        BufferedImage screen = new BufferedImage(2560, 1440, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = screen.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, screen.getWidth(), screen.getHeight());
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        // 125% 显示缩放下，发送端 500 逻辑像素的二维码在物理像素截图里是 625 像素。
        graphics.drawImage(loadDenseQr(), 150, 75, 625, 610, null);
        graphics.dispose();

        List<byte[]> frames = new QrScanner().scan(screen);

        assertFalse(frames.isEmpty(), "高 DPI 物理像素截图应能识别密集二维码");
    }

    private static BufferedImage loadDenseQr() throws IOException {
        try (InputStream in = DenseQrCaptureTest.class
                .getResourceAsStream("/testdata/dense-qr.png")) {
            assertNotNull(in, "缺少测试用二维码图片 testdata/dense-qr.png");
            return ImageIO.read(in);
        }
    }
}

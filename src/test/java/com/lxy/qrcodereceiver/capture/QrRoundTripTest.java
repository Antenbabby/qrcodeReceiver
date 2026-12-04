package com.lxy.qrcodereceiver.capture;

import com.github.luben.zstd.Zstd;
import com.lxy.qrcodereceiver.TestFrames;
import com.lxy.qrcodereceiver.core.QrTransferSession;
import com.lxy.qrcodereceiver.protocol.PayloadType;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class QrRoundTripTest {

    @Test
    void decodesFrameBytesFromGeneratedQrImage() throws Exception {
        String text = "端到端二维码回环测试 ✓\n第二行内容";
        byte[] original = text.getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[] frame = TestFrames.meta(PayloadType.TEXT, true, original.length, compressed.length,
                1, "UTF-8", null, compressed);

        BufferedImage image = QrImages.encode(frame, 640);
        List<byte[]> scanned = new QrScanner().scan(image);

        assertFalse(scanned.isEmpty(), "应识别出二维码");
        assertArrayEquals(frame, scanned.get(0), "二维码载荷字节应完整还原");

        QrTransferSession session = new QrTransferSession();
        QrTransferSession.FeedResult result = session.accept(scanned.get(0));

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertEquals(text, result.payload().text());
    }

    @Test
    void decodesInvertedQrImage() throws Exception {
        String text = "反色二维码测试";
        byte[] original = text.getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[] frame = TestFrames.meta(PayloadType.TEXT, true, original.length, compressed.length,
                1, "UTF-8", null, compressed);
        BufferedImage normal = QrImages.encode(frame, 640);
        BufferedImage inverted = new BufferedImage(normal.getWidth(), normal.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < normal.getHeight(); y++) {
            for (int x = 0; x < normal.getWidth(); x++) {
                inverted.setRGB(x, y, normal.getRGB(x, y) ^ 0xFFFFFF);
            }
        }

        List<byte[]> scanned = new QrScanner().scan(inverted);

        assertFalse(scanned.isEmpty(), "反色二维码应能识别");
        assertArrayEquals(frame, scanned.get(0));
    }

    @Test
    void ignoresImageWithoutQrCode() {
        BufferedImage blank = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);

        List<byte[]> scanned = new QrScanner().scan(blank);

        assertEquals(0, scanned.size());
    }
}

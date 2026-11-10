package com.lxy.qrcodereceiver.capture;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.ResultMetadataType;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.qrcode.QRCodeMultiReader;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 从截图中识别所有二维码，并尽量还原二维码里承载的原始字节（而不只是文本）。
 */
public final class QrScanner {
    private final QRCodeMultiReader reader = new QRCodeMultiReader();
    private final Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);

    public QrScanner() {
        hints.put(DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, StandardCharsets.ISO_8859_1.name());
    }

    public List<byte[]> scan(BufferedImage image) {
        try {
            BinaryBitmap bitmap = new BinaryBitmap(
                    new HybridBinarizer(new BufferedImageLuminanceSource(image)));
            Result[] results = reader.decodeMultiple(bitmap, hints);
            List<byte[]> frames = new ArrayList<>(results.length);
            for (Result result : results) {
                byte[] frame = payloadBytes(result);
                if (frame.length > 0) {
                    frames.add(frame);
                }
            }
            return frames;
        } catch (NotFoundException e) {
            return List.of();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static byte[] payloadBytes(Result result) {
        Map<ResultMetadataType, Object> metadata = result.getResultMetadata();
        Object segments = metadata == null ? null : metadata.get(ResultMetadataType.BYTE_SEGMENTS);
        if (segments instanceof List<?> list && !list.isEmpty()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (Object segment : list) {
                if (segment instanceof byte[] bytes) {
                    out.writeBytes(bytes);
                }
            }
            byte[] candidate = out.toByteArray();
            if (candidate.length > 0 && isFramePrefix(candidate[0])) {
                return candidate;
            }
        }
        return result.getText().getBytes(StandardCharsets.ISO_8859_1);
    }

    private static boolean isFramePrefix(byte b) {
        return b == 'M' || b == 'D';
    }
}

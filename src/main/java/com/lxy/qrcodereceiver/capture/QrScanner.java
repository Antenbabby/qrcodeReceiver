package com.lxy.qrcodereceiver.capture;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.ResultMetadataType;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.multi.qrcode.QRCodeMultiReader;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * 从截图中识别所有二维码，并尽量还原二维码里承载的原始字节（而不只是文本）。
 * 密集二维码在屏幕上显示较小时模块像素不足，会逐级放大后重试。
 */
public final class QrScanner {
    private static final int MAX_SCALED_PIXELS = 12_000_000;
    private static final int HEAVY_UPSCALE_MAX_PIXELS = 1_500_000;
    private static final int[] UPSCALE_FACTORS = {2, 3};

    private final QRCodeMultiReader reader = new QRCodeMultiReader();
    private final MultiFormatReader singleReader = new MultiFormatReader();
    private final MultiFormatReader fastReader = new MultiFormatReader();
    private final Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
    private final Map<DecodeHintType, Object> singleHints = new EnumMap<>(DecodeHintType.class);
    private final Map<DecodeHintType, Object> fastHints = new EnumMap<>(DecodeHintType.class);

    public QrScanner() {
        hints.put(DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.CHARACTER_SET, StandardCharsets.ISO_8859_1.name());
        hints.put(DecodeHintType.ALSO_INVERTED, Boolean.TRUE);
        singleHints.putAll(hints);
        fastHints.put(DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.QR_CODE));
        fastHints.put(DecodeHintType.CHARACTER_SET, StandardCharsets.ISO_8859_1.name());
    }

    public synchronized List<byte[]> scan(BufferedImage image) {
        byte[] fast = fastDecode(image, false);
        if (fast != null) {
            return List.of(fast);
        }
        fast = fastDecode(image, true);
        if (fast != null) {
            return List.of(fast);
        }

        List<byte[]> frames = decode(image);
        if (!frames.isEmpty()) {
            return frames;
        }
        byte[] single = decodeSingle(image);
        if (single != null) {
            return List.of(single);
        }

        long originalPixels = (long) image.getWidth() * image.getHeight();
        for (int factor : UPSCALE_FACTORS) {
            long pixels = originalPixels * factor * factor;
            if (pixels > MAX_SCALED_PIXELS) {
                continue;
            }
            BufferedImage scaled = upscale(image, factor);
            fast = fastDecode(scaled, false);
            if (fast != null) {
                return List.of(fast);
            }
            fast = fastDecode(scaled, true);
            if (fast != null) {
                return List.of(fast);
            }
            if (originalPixels <= HEAVY_UPSCALE_MAX_PIXELS) {
                frames = decode(scaled);
                if (!frames.isEmpty()) {
                    return frames;
                }
                single = decodeSingle(scaled);
                if (single != null) {
                    return List.of(single);
                }
            }
        }
        return List.of();
    }

    private byte[] fastDecode(BufferedImage image, boolean inverted) {
        try {
            BufferedImageLuminanceSource source = new BufferedImageLuminanceSource(image);
            BinaryBitmap bitmap = new BinaryBitmap(
                    new HybridBinarizer(inverted ? source.invert() : source));
            Result result = fastReader.decode(bitmap, fastHints);
            byte[] frame = payloadBytes(result);
            return frame.length > 0 ? frame : null;
        } catch (NotFoundException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private byte[] decodeSingle(BufferedImage image) {
        BufferedImageLuminanceSource source = new BufferedImageLuminanceSource(image);
        byte[] frame = decodeSingle(new BinaryBitmap(new HybridBinarizer(source)));
        if (frame != null) {
            return frame;
        }
        return decodeSingle(new BinaryBitmap(new HybridBinarizer(source.invert())));
    }

    private byte[] decodeSingle(BinaryBitmap bitmap) {
        try {
            Result result = singleReader.decode(bitmap, singleHints);
            byte[] frame = payloadBytes(result);
            return frame.length > 0 ? frame : null;
        } catch (NotFoundException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private List<byte[]> decode(BufferedImage image) {
        BufferedImageLuminanceSource source = new BufferedImageLuminanceSource(image);
        List<byte[]> frames = decode(new BinaryBitmap(new HybridBinarizer(source)));
        if (!frames.isEmpty()) {
            return frames;
        }
        return decode(new BinaryBitmap(new HybridBinarizer(source.invert())));
    }

    private List<byte[]> decode(BinaryBitmap bitmap) {
        try {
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

    private static BufferedImage upscale(BufferedImage source, int factor) {
        int width = source.getWidth() * factor;
        int height = source.getHeight() * factor;
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = scaled.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(source, 0, 0, width, height, null);
        graphics.dispose();
        return scaled;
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

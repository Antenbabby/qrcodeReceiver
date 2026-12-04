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
    /**
     * Windows 显示缩放 125% 时，截屏拿到的是“放大 1.25 倍”的物理像素；按 0.8 缩回去
     * 正好还原发送端在 macOS / 100% 缩放下看到的像素密度。密度过高时二维码模块宽度
     * 不均，ZXing 反而容易采样失败，所以整张识别不到时补一次 0.8 倍重试。
     */
    private static final double REDUCE_FACTOR = 0.8;
    private static final long REDUCE_MIN_PIXELS = 1_500_000L;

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

        byte[] reduced = decodeReduced(image);
        if (reduced != null) {
            return List.of(reduced);
        }

        long originalPixels = (long) image.getWidth() * image.getHeight();
        for (int factor : UPSCALE_FACTORS) {
            long pixels = originalPixels * factor * factor;
            if (pixels > MAX_SCALED_PIXELS) {
                continue;
            }
            BufferedImage scaled = resample(image, factor);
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

    /**
     * 高分辨率截图（例如 2560x1440）上的二维码有时模块宽度不匀，按 0.8 倍缩小后
     * 采样网格更规整，识别率反而更高。只在整张图都没识别到、且图片足够大时才做，
     * 不影响正常路径的耗时。
     */
    private byte[] decodeReduced(BufferedImage image) {
        if ((long) image.getWidth() * image.getHeight() < REDUCE_MIN_PIXELS) {
            return null;
        }
        BufferedImage reduced = resample(image, REDUCE_FACTOR);
        byte[] frame = fastDecode(reduced, false);
        if (frame != null) {
            return frame;
        }
        return decodeSingle(reduced);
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

    private static BufferedImage resample(BufferedImage source, double factor) {
        int width = Math.max(1, (int) Math.round(source.getWidth() * factor));
        int height = Math.max(1, (int) Math.round(source.getHeight() * factor));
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

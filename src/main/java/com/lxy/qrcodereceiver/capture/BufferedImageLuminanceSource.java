package com.lxy.qrcodereceiver.capture;

import com.google.zxing.LuminanceSource;

import java.awt.image.BufferedImage;

public final class BufferedImageLuminanceSource extends LuminanceSource {
    private final int[] argb;
    private final int dataWidth;
    private final int left;
    private final int top;

    public BufferedImageLuminanceSource(BufferedImage image) {
        this(image, 0, 0, image.getWidth(), image.getHeight());
    }

    public BufferedImageLuminanceSource(BufferedImage image, int left, int top, int width, int height) {
        super(width, height);
        if (left + width > image.getWidth() || top + height > image.getHeight()) {
            throw new IllegalArgumentException("裁剪区域超出图片范围");
        }
        this.dataWidth = image.getWidth();
        this.left = left;
        this.top = top;
        this.argb = image.getRGB(0, 0, dataWidth, image.getHeight(), null, 0, dataWidth);
    }

    @Override
    public byte[] getRow(int y, byte[] row) {
        if (y < 0 || y >= getHeight()) {
            throw new IllegalArgumentException("行号超出范围: " + y);
        }
        int width = getWidth();
        if (row == null || row.length < width) {
            row = new byte[width];
        }
        int offset = (y + top) * dataWidth + left;
        for (int x = 0; x < width; x++) {
            row[x] = toLuminance(argb[offset + x]);
        }
        return row;
    }

    @Override
    public byte[] getMatrix() {
        int width = getWidth();
        int height = getHeight();
        byte[] matrix = new byte[width * height];
        int output = 0;
        for (int y = 0; y < height; y++) {
            int offset = (y + top) * dataWidth + left;
            for (int x = 0; x < width; x++) {
                matrix[output++] = toLuminance(argb[offset + x]);
            }
        }
        return matrix;
    }

    private static byte toLuminance(int pixel) {
        int r = (pixel >> 16) & 0xFF;
        int g = (pixel >> 8) & 0xFF;
        int b = pixel & 0xFF;
        return (byte) ((r * 306 + g * 601 + b * 117) >> 10);
    }
}

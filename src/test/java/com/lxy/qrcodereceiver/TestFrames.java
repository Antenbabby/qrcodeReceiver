package com.lxy.qrcodereceiver;

import com.lxy.qrcodereceiver.protocol.PayloadType;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class TestFrames {
    private TestFrames() {
    }

    public static byte[] meta(PayloadType type, boolean zstd, long originalLength, long compressedLength,
                              int totalFrames, String encoding, String fileName, byte[] payload) {
        StringBuilder header = new StringBuilder("M");
        header.append("|t=").append(type == PayloadType.TEXT ? "text" : "file");
        header.append("|zstd=").append(zstd ? 1 : 0);
        header.append("|r=").append(originalLength);
        header.append("|z=").append(compressedLength);
        header.append("|n=").append(totalFrames);
        if (encoding != null) {
            header.append("|enc=").append(encoding);
        }
        if (fileName != null) {
            header.append("|name=").append(fileName);
        }
        header.append('\n');
        return concat(header.toString().getBytes(StandardCharsets.UTF_8), payload);
    }

    public static byte[] data(int sequence, int total, byte[] payload) {
        return concat(("D|" + sequence + "|" + total + "|").getBytes(StandardCharsets.ISO_8859_1),
                payload);
    }

    public static byte[] concat(byte[]... arrays) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] array : arrays) {
            out.writeBytes(array);
        }
        return out.toByteArray();
    }

    public static byte[][] split(byte[] data, int parts) {
        int chunk = (data.length + parts - 1) / parts;
        byte[][] result = new byte[parts][];
        int offset = 0;
        for (int i = 0; i < parts; i++) {
            int length = Math.min(chunk, data.length - offset);
            result[i] = Arrays.copyOfRange(data, offset, offset + length);
            offset += length;
        }
        return result;
    }
}

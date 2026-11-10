package com.lxy.qrcodereceiver.core;

import com.lxy.qrcodereceiver.protocol.PayloadType;

import java.nio.charset.Charset;

public record RestoredPayload(PayloadType type, byte[] data, Charset charset, String fileName) {

    public String text() {
        return new String(data, charset);
    }
}

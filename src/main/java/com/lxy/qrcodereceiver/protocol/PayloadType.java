package com.lxy.qrcodereceiver.protocol;

import java.util.Locale;

public enum PayloadType {
    TEXT,
    FILE;

    public static PayloadType fromToken(String token) {
        if (token == null) {
            return null;
        }
        return switch (token.strip().toLowerCase(Locale.ROOT)) {
            case "t", "text", "txt" -> TEXT;
            case "f", "file", "bin", "binary" -> FILE;
            default -> null;
        };
    }
}

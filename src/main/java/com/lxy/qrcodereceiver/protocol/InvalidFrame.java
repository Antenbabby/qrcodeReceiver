package com.lxy.qrcodereceiver.protocol;

public record InvalidFrame(String reason) implements Frame {
}

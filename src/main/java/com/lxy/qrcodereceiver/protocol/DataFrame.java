package com.lxy.qrcodereceiver.protocol;

/**
 * 数据帧：D|序号|总数|载荷。序号从 1 开始，载荷是压缩流的一段原始字节。
 */
public record DataFrame(int sequence, int total, byte[] payload) implements Frame {
}

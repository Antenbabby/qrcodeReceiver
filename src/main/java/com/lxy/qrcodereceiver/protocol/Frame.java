package com.lxy.qrcodereceiver.protocol;

/**
 * 一个二维码承载的原始帧。META 帧以 M 开头，数据帧以 D 开头。
 */
public sealed interface Frame permits MetaFrame, DataFrame, InvalidFrame {
}

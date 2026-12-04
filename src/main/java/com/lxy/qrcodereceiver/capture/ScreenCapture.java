package com.lxy.qrcodereceiver.capture;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * 截屏实现。不同平台取像素的方式不同：
 * macOS 用 Java Robot 即可拿到原生分辨率；Windows 在显示缩放不是 100% 时，
 * Robot 只返回逻辑分辨率（例如 2560x1440 的屏幕被缩成 2048x1152），
 * 二维码细节会被抹掉，因此 Windows 走 GDI 直接取物理像素。
 */
public interface ScreenCapture {

    /**
     * 按屏幕顺序截图；指定区域时只返回该区域一张。
     */
    List<BufferedImage> capture();

    int screenCount();

    /**
     * 用于日志和界面展示的实现描述，例如“Windows 原生截屏（物理像素，1 个屏幕）”。
     */
    String describe();

    /**
     * 是否按物理像素截屏（Windows GDI 为 true，Java Robot 为 false）。
     */
    default boolean nativePixels() {
        return false;
    }
}

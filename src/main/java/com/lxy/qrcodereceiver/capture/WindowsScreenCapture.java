package com.lxy.qrcodereceiver.capture;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinGDI;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinUser;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.List;

/**
 * Windows 原生截屏：通过 GDI 的 BitBlt 直接从屏幕设备上下文取物理像素。
 *
 * <p>为什么不用 java.awt.Robot：Java 会按 Windows 的显示缩放（125% / 150%）工作，
 * 2560x1440、125% 缩放的屏幕经 Robot 截出来只有 2048x1152，二维码模块被重采样糊掉，
 * 小尺寸二维码识别率明显下降。屏幕 DC 上的 BitBlt 始终是物理像素，与 Java 的 UI
 * 缩放无关，因此这里能得到 2560x1440 的原始截图。
 *
 * <p>坐标说明：{@code --region} 与屏幕矩形都按物理像素解释；多显示器时使用虚拟桌面
 * 坐标（主屏左上角为原点，左侧 / 上方屏幕可能为负坐标）。
 */
final class WindowsScreenCapture implements ScreenCapture {
    private static final int SRCCOPY = 0x00CC0020;
    private static final int CAPTUREBLT = 0x40000000;
    /** DESKTOPHORZRES / DESKTOPVERTRES：整个虚拟桌面的物理像素尺寸。 */
    private static final int DESKTOPHORZRES = 118;
    private static final int DESKTOPVERTRES = 117;

    private final Rectangle region;
    private final List<Target> targets = new ArrayList<>();
    private List<Rectangle> cachedRects = List.of();

    private WindowsScreenCapture(Rectangle region) {
        this.region = region;
    }

    static WindowsScreenCapture create(Rectangle region) {
        WindowsScreenCapture capture = new WindowsScreenCapture(region);
        // 立即枚举一次，让“原生截屏不可用”在构造期就暴露出来，方便回退到 Robot。
        List<Rectangle> rects = capture.planRects();
        if (rects.isEmpty()) {
            throw new IllegalStateException("没有检测到可用显示器");
        }
        capture.rebuild(rects);
        return capture;
    }

    @Override
    public synchronized List<BufferedImage> capture() {
        WinDef.HDC screen = User32.INSTANCE.GetDC(null);
        if (screen == null || Pointer.nativeValue(screen.getPointer()) == 0) {
            throw new IllegalStateException("GetDC(null) 失败");
        }
        try {
            List<Rectangle> rects = planRects();
            if (!rects.equals(cachedRects)) {
                rebuild(rects);
            }
            List<BufferedImage> images = new ArrayList<>(targets.size());
            for (Target target : targets) {
                images.add(grab(target, screen));
            }
            return images;
        } finally {
            User32.INSTANCE.ReleaseDC(null, screen);
        }
    }

    @Override
    public int screenCount() {
        return cachedRects.isEmpty() ? 1 : cachedRects.size();
    }

    @Override
    public boolean nativePixels() {
        return true;
    }

    @Override
    public String describe() {
        if (region != null) {
            return "Windows 原生截屏（GDI 物理像素，区域 "
                    + region.width + "x" + region.height + "）";
        }
        return "Windows 原生截屏（GDI 物理像素，" + screenCount() + " 个屏幕）";
    }

    private List<Rectangle> planRects() {
        if (region != null) {
            return List.of(region);
        }
        return physicalMonitors();
    }

    private void rebuild(List<Rectangle> rects) {
        disposeTargets();
        cachedRects = List.copyOf(rects);
        for (Rectangle rect : rects) {
            targets.add(new Target(rect));
        }
    }

    private static List<Rectangle> physicalMonitors() {
        List<Rectangle> monitors = new ArrayList<>();
        WinUser.MONITORENUMPROC callback = (monitor, hdc, rect, data) -> {
            WinUser.MONITORINFO info = new WinUser.MONITORINFO();
            info.cbSize = info.size();
            if (User32.INSTANCE.GetMonitorInfo(monitor, info).booleanValue()) {
                WinDef.RECT r = info.rcMonitor;
                monitors.add(new Rectangle(r.left, r.top, r.right - r.left, r.bottom - r.top));
            }
            return 1;
        };
        if (!User32.INSTANCE.EnumDisplayMonitors(null, null, callback, null).booleanValue()) {
            throw new IllegalStateException("EnumDisplayMonitors 失败: " + Kernel32.INSTANCE.GetLastError());
        }
        return toPhysical(monitors);
    }

    /**
     * 如果 JVM 没有开 DPI 感知（例如 {@code -Dsun.java2d.dpiaware=false}），
     * 显示器矩形会是逻辑坐标，此时按桌面物理尺寸统一放大，避免只截到屏幕左上角一块。
     */
    private static List<Rectangle> toPhysical(List<Rectangle> monitors) {
        if (monitors.isEmpty()) {
            return monitors;
        }
        Rectangle union = new Rectangle(monitors.get(0));
        for (Rectangle r : monitors) {
            union = union.union(r);
        }
        int physicalWidth;
        int physicalHeight;
        WinDef.HDC screen = User32.INSTANCE.GetDC(null);
        try {
            physicalWidth = GDI32.INSTANCE.GetDeviceCaps(screen, DESKTOPHORZRES);
            physicalHeight = GDI32.INSTANCE.GetDeviceCaps(screen, DESKTOPVERTRES);
        } finally {
            User32.INSTANCE.ReleaseDC(null, screen);
        }
        if (physicalWidth <= 0 || physicalHeight <= 0
                || physicalWidth == union.width || union.width <= 0) {
            return monitors;
        }
        double scaleX = (double) physicalWidth / union.width;
        double scaleY = physicalHeight > 0 && union.height > 0
                ? (double) physicalHeight / union.height
                : scaleX;
        List<Rectangle> scaled = new ArrayList<>(monitors.size());
        for (Rectangle r : monitors) {
            int x = union.x + (int) Math.round((r.x - union.x) * scaleX);
            int y = union.y + (int) Math.round((r.y - union.y) * scaleY);
            int width = Math.max(1, (int) Math.round(r.width * scaleX));
            int height = Math.max(1, (int) Math.round(r.height * scaleY));
            scaled.add(new Rectangle(x, y, width, height));
        }
        return scaled;
    }

    private static BufferedImage grab(Target target, WinDef.HDC screen) {
        Rectangle rect = target.rect;
        if (target.bitmap == null) {
            target.open(screen);
        }
        if (!GDI32.INSTANCE.BitBlt(target.memory, 0, 0, rect.width, rect.height,
                screen, rect.x, rect.y, SRCCOPY | CAPTUREBLT)) {
            throw new IllegalStateException("BitBlt 失败: " + Kernel32.INSTANCE.GetLastError());
        }
        int lines = GDI32.INSTANCE.GetDIBits(target.memory, target.bitmap, 0, rect.height,
                target.pixels, target.info, WinGDI.DIB_RGB_COLORS);
        if (lines != rect.height) {
            throw new IllegalStateException("GetDIBits 返回 " + lines + " 行，期望 " + rect.height);
        }
        BufferedImage image = new BufferedImage(rect.width, rect.height, BufferedImage.TYPE_INT_RGB);
        int[] pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        target.pixels.read(0, pixels, 0, pixels.length);
        for (int i = 0; i < pixels.length; i++) {
            // DIB 里是 BGRA，小端读成 int 后高字节是填充位，清掉即可得到 0x00RRGGBB。
            pixels[i] &= 0xFFFFFF;
        }
        return image;
    }

    private void disposeTargets() {
        for (Target target : targets) {
            target.close();
        }
        targets.clear();
    }

    /** 每个显示器复用一个 DIB / 内存块，避免 300ms 一次截图时的反复分配。 */
    private static final class Target implements AutoCloseable {
        final Rectangle rect;
        WinDef.HDC memory;
        WinDef.HBITMAP bitmap;
        WinNT.HANDLE previous;
        Memory pixels;
        WinGDI.BITMAPINFO info;

        Target(Rectangle rect) {
            this.rect = rect;
        }

        void open(WinDef.HDC screen) {
            int width = rect.width;
            int height = rect.height;
            memory = GDI32.INSTANCE.CreateCompatibleDC(screen);
            bitmap = GDI32.INSTANCE.CreateCompatibleBitmap(screen, width, height);
            if (memory == null || Pointer.nativeValue(memory.getPointer()) == 0
                    || bitmap == null || Pointer.nativeValue(bitmap.getPointer()) == 0) {
                throw new IllegalStateException("创建兼容位图失败: " + Kernel32.INSTANCE.GetLastError());
            }
            previous = GDI32.INSTANCE.SelectObject(memory, bitmap);
            info = new WinGDI.BITMAPINFO();
            info.bmiHeader.biSize = info.bmiHeader.size();
            info.bmiHeader.biWidth = width;
            info.bmiHeader.biHeight = -height; // 负高度 = 自上而下，省去翻转
            info.bmiHeader.biPlanes = 1;
            info.bmiHeader.biBitCount = 32;
            info.bmiHeader.biCompression = WinGDI.BI_RGB;
            pixels = new Memory((long) width * height * 4L);
        }

        @Override
        public void close() {
            if (memory != null && bitmap != null) {
                GDI32.INSTANCE.SelectObject(memory, previous);
                GDI32.INSTANCE.DeleteObject(bitmap);
                GDI32.INSTANCE.DeleteDC(memory);
            }
            memory = null;
            bitmap = null;
            previous = null;
            pixels = null;
            info = null;
        }
    }
}

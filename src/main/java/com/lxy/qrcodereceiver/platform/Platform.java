package com.lxy.qrcodereceiver.platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * 平台差异集中在这里：截屏权限、全局快捷键限制、控制台编码等提示文案。
 * macOS 需要用户手动授予录屏与辅助功能权限；Windows 一般不需要，但截屏可能被
 * 受保护内容、UAC 桌面或远程会话影响，因此两边的排障话术不同。
 */
public final class Platform {

    public enum Os {
        WINDOWS,
        MAC,
        LINUX,
        OTHER
    }

    private static final Os CURRENT = detect();
    private static volatile Path downloadsCache;

    private Platform() {
    }

    public static Os os() {
        return CURRENT;
    }

    public static boolean isWindows() {
        return CURRENT == Os.WINDOWS;
    }

    public static boolean isMac() {
        return CURRENT == Os.MAC;
    }

    public static String displayName() {
        return switch (CURRENT) {
            case WINDOWS -> "Windows";
            case MAC -> "macOS";
            case LINUX -> "Linux";
            case OTHER -> System.getProperty("os.name", "未知系统");
        };
    }

    /**
     * 截屏拿不到内容（全黑）时的排障建议。
     */
    public static String screenCaptureHint() {
        return switch (CURRENT) {
            case MAC -> "macOS 请到“系统设置 → 隐私与安全性 → 屏幕录制”为当前宿主应用"
                    + "（Claude / Terminal / IDEA 等）授权，然后完全退出并重新打开该应用。";
            case WINDOWS -> "Windows 通常无需额外授权。若始终全黑，请确认：程序没有在锁屏或"
                    + "已断开的远程会话里运行；没有落在 UAC 安全桌面；目标窗口不是受保护内容"
                    + "（部分 DRM 播放器、某些银行 / 安全软件窗口）。以管理员身份运行的窗口也会让"
                    + "普通权限程序截到黑块，可尝试用管理员身份启动本程序。";
            case LINUX -> "Linux 下请确认当前会话有可用的 X11 / Wayland 桌面；"
                    + "Wayland 会话可能限制程序直接读取屏幕，可改用 X11 会话或桌面自带的截屏授权。";
            case OTHER -> "请确认当前会话有可用的桌面，且程序没有被安全策略限制截屏。";
        };
    }

    /**
     * 全局快捷键注册失败时的说明。
     */
    public static String hotkeyHint() {
        return switch (CURRENT) {
            case MAC -> "请为终端 / Java 授予“辅助功能”权限，或直接使用窗口按钮。";
            case WINDOWS -> "可能是热键被其他程序占用（输入法、显卡驱动、录屏软件），"
                    + "或当前会话不允许安装键盘钩子（例如以其他用户身份运行、"
                    + "程序运行在受保护桌面）。可换用窗口按钮操作。";
            case LINUX -> "请确认当前会话允许程序安装全局键盘钩子（X11 下通常可以，Wayland 可能需要额外授权）。";
            case OTHER -> "请确认当前会话允许程序注册全局快捷键，或直接使用窗口按钮。";
        };
    }

    /**
     * 快捷键组合的展示文案。Windows 习惯写成 Ctrl+Alt+Q，macOS 同样使用 Control 键，
     * 但界面提示中会标注“若被系统占用可改用窗口按钮”。
     */
    public static String hotkeySummary() {
        return "Ctrl+Alt+Q 开始/停止 · Ctrl+Alt+R 扫一次 · Esc 停止";
    }

    /**
     * 界面首次使用提示：各平台要让用户先确认的授权 / 使用前提。
     */
    public static String firstRunHint() {
        return switch (CURRENT) {
            case MAC -> "首次在 macOS 使用，请到“系统设置 → 隐私与安全性”为终端 / Java\n"
                    + "开启“屏幕录制”与“辅助功能”权限，授权后完全退出并重新打开。";
            case WINDOWS -> "Windows 下无需额外授权。若二维码显示在以管理员身份运行的窗口里，\n"
                    + "请同样以管理员身份启动本程序，否则那块区域可能被截成黑块。";
            case LINUX -> "Linux 下请确认当前会话允许程序读取屏幕（X11 一般可以，Wayland 可能受限）。";
            case OTHER -> "请确认当前会话允许程序读取屏幕与注册全局快捷键。";
        };
    }

    /**
     * 系统“下载”目录：接收到的文件默认保存到这里。
     *
     * <p>Windows 读取注册表里的 Downloads 已知文件夹，用户把下载目录重定向到其他磁盘时
     * 也能跟随；macOS / Linux 使用 {@code ~/Downloads}。
     */
    public static Path downloadsDirectory() {
        Path cached = downloadsCache;
        if (cached != null) {
            return cached;
        }
        Path home = Path.of(System.getProperty("user.home", "."));
        Path resolved = null;
        if (CURRENT == Os.WINDOWS) {
            try {
                resolved = WindowsKnownFolders.downloads();
            } catch (RuntimeException | LinkageError ignored) {
                // JNA 不可用或注册表读取失败时退回默认位置
            }
        }
        if (resolved != null && resolved.getRoot() != null
                && !Files.exists(resolved.getRoot())) {
            // 下载目录被重定向到暂时未挂载的磁盘时，退回用户目录，避免启动即失败。
            resolved = null;
        }
        if (resolved == null) {
            resolved = home.resolve("Downloads");
        }
        downloadsCache = resolved;
        return resolved;
    }

    private static Os detect() {
        String name = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (name.startsWith("windows")) {
            return Os.WINDOWS;
        }
        if (name.contains("mac") || name.contains("darwin")) {
            return Os.MAC;
        }
        if (name.contains("linux")) {
            return Os.LINUX;
        }
        return Os.OTHER;
    }
}

package com.lxy.qrcodereceiver.platform;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 读取 Windows 的“下载”已知文件夹。
 *
 * <p>不能直接拼 {@code %USERPROFILE%\Downloads}：用户可以把下载目录重定向到别的磁盘
 * （例如 {@code E:\迅雷下载}），此时代理解析出来的路径才是系统真实使用的下载目录。
 */
final class WindowsKnownFolders {

    /** FOLDERID_Downloads 的 GUID，在注册表里以这个名字保存。 */
    private static final String DOWNLOADS_ID = "{374DE290-123F-4565-9164-39C4925E467B}";

    private static final String USER_SHELL_FOLDERS =
            "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders";
    private static final String SHELL_FOLDERS =
            "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\Shell Folders";

    private static final Pattern ENV_VARIABLE = Pattern.compile("%([^%]+)%");

    private WindowsKnownFolders() {
    }

    static Path downloads() {
        // User Shell Folders 存的是可展开字符串（可能含 %USERPROFILE%），
        // Shell Folders 存的是展开后的路径，两个都试一次。
        String raw = read(USER_SHELL_FOLDERS);
        Path resolved = toPath(raw);
        if (resolved != null) {
            return resolved;
        }
        return toPath(read(SHELL_FOLDERS));
    }

    private static String read(String key) {
        try {
            return Advapi32Util.registryGetExpandableStringValue(
                    WinReg.HKEY_CURRENT_USER, key, DOWNLOADS_ID);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Path toPath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String expanded = expand(value.strip());
        if (expanded == null || expanded.isBlank() || expanded.indexOf('%') >= 0) {
            return null;
        }
        try {
            Path path = Path.of(expanded);
            return path.isAbsolute() ? path : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String expand(String value) {
        Matcher matcher = ENV_VARIABLE.matcher(value);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String replacement;
            if ("USERPROFILE".equalsIgnoreCase(name)) {
                replacement = System.getProperty("user.home", "");
            } else {
                replacement = System.getenv(name);
            }
            if (replacement == null) {
                return null;
            }
            matcher.appendReplacement(builder, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(builder);
        return builder.toString();
    }
}

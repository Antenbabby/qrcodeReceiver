package com.lxy.qrcodereceiver.platform;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformTest {

    @Test
    void detectsACurrentPlatform() {
        assertNotNull(Platform.os());
        assertFalse(Platform.displayName().isBlank());
        assertTrue(Platform.isWindows() || Platform.isMac()
                || Platform.os() == Platform.Os.LINUX || Platform.os() == Platform.Os.OTHER);
    }

    @Test
    void everyPlatformExplainsHowToFixBlankCaptures() {
        String hint = Platform.screenCaptureHint();
        assertFalse(hint.isBlank());
        if (Platform.isWindows()) {
            assertTrue(hint.contains("Windows"), "Windows 提示应讲清系统相关原因: " + hint);
        } else if (Platform.isMac()) {
            assertTrue(hint.contains("屏幕录制"), "macOS 提示应指向录屏权限: " + hint);
        }
    }

    @Test
    void explainsHotkeyFailuresForThePlatform() {
        String hint = Platform.hotkeyHint();
        assertFalse(hint.isBlank());
        if (Platform.isWindows()) {
            assertTrue(hint.contains("热键") || hint.contains("钩子"), hint);
        } else if (Platform.isMac()) {
            assertTrue(hint.contains("辅助功能"), hint);
        }
    }

    @Test
    void sharesOneHotkeySummaryForAllPlatforms() {
        String summary = Platform.hotkeySummary();

        assertTrue(summary.contains("Ctrl+Alt+Q"));
        assertTrue(summary.contains("Ctrl+Alt+R"));
        assertTrue(summary.contains("Esc"));
    }

    @Test
    void firstRunHintIsPlatformSpecific() {
        String hint = Platform.firstRunHint();

        assertFalse(hint.isBlank());
        if (Platform.isMac()) {
            assertTrue(hint.contains("系统设置"));
        }
    }

    @Test
    void downloadsDirectoryIsAnAbsolutePath() {
        var downloads = Platform.downloadsDirectory();

        assertTrue(downloads.isAbsolute(), "下载目录应为绝对路径: " + downloads);
        assertFalse(downloads.toString().isBlank());
        assertFalse(downloads.getFileName().toString().contains(":"), "不应残留未展开的环境变量: " + downloads);
        // 同一进程内应稳定（缓存后不会因为调用次数变化）
        assertTrue(downloads.equals(Platform.downloadsDirectory()));
    }
}

package com.lxy.qrcodereceiver.service;

import com.lxy.qrcodereceiver.core.RestoredPayload;
import com.lxy.qrcodereceiver.protocol.PayloadType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ResultSaverTest {

    @TempDir
    Path tempDir;

    @Test
    void savesTextBytesAndAvoidsOverwrite() throws IOException {
        ResultSaver saver = new ResultSaver(tempDir);
        byte[] data = "你好，世界".getBytes(StandardCharsets.UTF_8);
        RestoredPayload payload = new RestoredPayload(PayloadType.TEXT, data, StandardCharsets.UTF_8, null);

        Path first = saver.save(payload);
        Path second = saver.save(payload);

        assertNotEquals(first, second);
        assertArrayEquals(data, Files.readAllBytes(first));
        assertEquals(tempDir.toAbsolutePath().normalize(), first.getParent());
    }

    @Test
    void stripsPathTraversalFromFileName() {
        assertEquals("evil.sh", ResultSaver.sanitize("../../evil.sh"));
        assertEquals("evil.sh", ResultSaver.sanitize("..\\..\\evil.sh"));
        assertEquals("", ResultSaver.sanitize(".."));
        assertEquals("a_b.txt", ResultSaver.sanitize("a:b.txt"));
    }

    @Test
    void appliesWindowsFileNamingRules() {
        // 保留设备名带扩展名同样无效
        assertEquals("_CON.txt", ResultSaver.sanitize("CON.txt", true));
        assertEquals("_nul", ResultSaver.sanitize("nul", true));
        assertEquals("_COM1.log", ResultSaver.sanitize("COM1.log", true));
        // 结尾的点和空格会被 Windows 静默丢弃
        assertEquals("report", ResultSaver.sanitize("report. ", true));
        assertEquals("a", ResultSaver.sanitize("a...", true));
        // 普通名字不受影响
        assertEquals("console.txt", ResultSaver.sanitize("console.txt", true));
        assertEquals("COM10.txt", ResultSaver.sanitize("COM10.txt", true));
    }

    @Test
    void keepsUnixNamingWhenNotOnWindows() {
        assertEquals("CON.txt", ResultSaver.sanitize("CON.txt", false));
        assertEquals("report.", ResultSaver.sanitize("report.", false));
    }

    @Test
    void savesWindowsReservedNameInsideOutputDirectory() throws IOException {
        ResultSaver saver = new ResultSaver(tempDir);
        RestoredPayload payload = new RestoredPayload(PayloadType.FILE, new byte[]{7},
                StandardCharsets.UTF_8, "CON.txt");

        Path saved = saver.save(payload);

        assertEquals("_CON.txt", saved.getFileName().toString());
        assertEquals(tempDir.toAbsolutePath().normalize(), saved.getParent());
        assertArrayEquals(new byte[]{7}, Files.readAllBytes(saved));
    }

    @Test
    void savesFileInsideOutputDirectory() throws IOException {
        ResultSaver saver = new ResultSaver(tempDir);
        byte[] content = new byte[]{1, 2, 3};
        RestoredPayload payload = new RestoredPayload(PayloadType.FILE, content,
                StandardCharsets.UTF_8, "../../evil.sh");

        Path saved = saver.save(payload);

        assertEquals("evil.sh", saved.getFileName().toString());
        assertEquals(tempDir.toAbsolutePath().normalize(), saved.getParent());
        assertArrayEquals(content, Files.readAllBytes(saved));
    }
}

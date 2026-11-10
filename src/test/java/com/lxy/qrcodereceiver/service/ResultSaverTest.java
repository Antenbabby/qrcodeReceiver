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

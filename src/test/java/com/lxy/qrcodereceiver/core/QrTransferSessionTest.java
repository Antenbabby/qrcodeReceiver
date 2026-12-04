package com.lxy.qrcodereceiver.core;

import com.github.luben.zstd.Zstd;
import com.lxy.qrcodereceiver.TestFrames;
import com.lxy.qrcodereceiver.protocol.PayloadType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QrTransferSessionTest {

    @Test
    void restoresSingleFrameText() {
        QrTransferSession session = new QrTransferSession();
        String text = "你好，二维码世界！";
        byte[] original = text.getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[] frame = TestFrames.meta(PayloadType.TEXT, true, original.length, compressed.length,
                1, "UTF-8", null, compressed);

        QrTransferSession.FeedResult result = session.accept(frame);

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertNotNull(result.payload());
        assertArrayEquals(original, result.payload().data());
        assertEquals(text, result.payload().text());
    }

    @Test
    void restoresCompactSenderFrame() {
        QrTransferSession session = new QrTransferSession();

        QrTransferSession.FeedResult result = session.accept(TestFrames.senderSampleFrame());

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertEquals("111", result.payload().text());
    }

    @Test
    void assemblesOutOfOrderFramesAndIgnoresDuplicates() {
        QrTransferSession session = new QrTransferSession();
        String text = "分片传输内容-".repeat(200);
        byte[] original = text.getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 4);

        QrTransferSession.FeedResult meta = session.accept(
                TestFrames.meta(PayloadType.TEXT, true, original.length, compressed.length,
                        parts.length, "UTF-8", null, new byte[0]));
        assertEquals(QrTransferSession.Status.PROGRESS, meta.status());
        assertEquals(0, meta.receivedFrames());

        QrTransferSession.FeedResult third = session.accept(TestFrames.data(3, parts.length, parts[2]));
        assertEquals(1, third.receivedFrames());

        QrTransferSession.FeedResult first = session.accept(TestFrames.data(1, parts.length, parts[0]));
        assertEquals(2, first.receivedFrames());

        QrTransferSession.FeedResult duplicate = session.accept(TestFrames.data(1, parts.length, parts[0]));
        assertEquals(QrTransferSession.Status.PROGRESS, duplicate.status());
        assertEquals(2, duplicate.receivedFrames());

        session.accept(TestFrames.data(2, parts.length, parts[1]));
        QrTransferSession.FeedResult last = session.accept(TestFrames.data(4, parts.length, parts[3]));

        assertEquals(QrTransferSession.Status.COMPLETE, last.status());
        assertEquals(text, last.payload().text());
    }

    @Test
    void restoresFileWithDeclaredName() {
        QrTransferSession session = new QrTransferSession();
        byte[] content = new byte[]{0, 1, 2, 3, (byte) 0xFF};
        byte[] compressed = Zstd.compress(content);
        byte[] frame = TestFrames.meta(PayloadType.FILE, true, content.length, compressed.length,
                1, "UTF-8", "报表 2026.pdf", compressed);

        QrTransferSession.FeedResult result = session.accept(frame);

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertEquals(PayloadType.FILE, result.payload().type());
        assertEquals("报表 2026.pdf", result.payload().fileName());
        assertArrayEquals(content, result.payload().data());
    }

    @Test
    void restoresUncompressedPayload() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "plain text".getBytes(StandardCharsets.UTF_8);
        byte[] frame = TestFrames.meta(PayloadType.TEXT, false, original.length, original.length,
                1, "UTF-8", null, original);

        QrTransferSession.FeedResult result = session.accept(frame);

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertEquals("plain text", result.payload().text());
    }

    @Test
    void failsWhenPayloadExceedsDeclaredZ() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "abc".getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 2);

        session.accept(TestFrames.meta(PayloadType.TEXT, true, original.length, compressed.length - 1,
                2, "UTF-8", null, new byte[0]));
        session.accept(TestFrames.data(1, 2, parts[0]));
        QrTransferSession.FeedResult result = session.accept(TestFrames.data(2, 2, parts[1]));

        assertEquals(QrTransferSession.Status.ERROR, result.status());
        assertTrue(result.message().contains("z="));
    }

    @Test
    void waitsWhenDeclaredZExceedsPayload() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "abc".getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 2);

        session.accept(TestFrames.meta(PayloadType.TEXT, true, original.length, compressed.length + 1,
                2, "UTF-8", null, new byte[0]));
        session.accept(TestFrames.data(1, 2, parts[0]));
        QrTransferSession.FeedResult result = session.accept(TestFrames.data(2, 2, parts[1]));

        assertEquals(QrTransferSession.Status.PROGRESS, result.status());
        assertTrue(result.message().contains("/" + (compressed.length + 1) + " 字节"));
    }

    @Test
    void completesWithMetaCountedAsFirstFrame() {
        QrTransferSession session = new QrTransferSession();
        String text = "META 作为第 1 帧，数据帧从 2 开始。";
        byte[] original = text.getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 2);

        QrTransferSession.FeedResult meta = session.accept(TestFrames.meta(
                PayloadType.TEXT, true, original.length, compressed.length, 3,
                "UTF-8", null, new byte[0]));
        assertEquals(QrTransferSession.Status.PROGRESS, meta.status());

        QrTransferSession.FeedResult second = session.accept(TestFrames.data(2, 3, parts[0]));
        assertEquals(QrTransferSession.Status.PROGRESS, second.status());

        QrTransferSession.FeedResult third = session.accept(TestFrames.data(3, 3, parts[1]));
        assertEquals(QrTransferSession.Status.COMPLETE, third.status());
        assertEquals(text, third.payload().text());
    }

    @Test
    void completesOnMetaWhenRealConventionFramesWereBuffered() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "buffered-real-convention".getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 2);

        session.accept(TestFrames.data(3, 3, parts[1]));
        session.accept(TestFrames.data(2, 3, parts[0]));

        QrTransferSession.FeedResult result = session.accept(TestFrames.meta(
                PayloadType.TEXT, true, original.length, compressed.length, 3,
                "UTF-8", null, new byte[0]));

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertEquals("buffered-real-convention", result.payload().text());
    }

    @Test
    void failsWhenRestoredLengthDoesNotMatchR() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "abc".getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[] frame = TestFrames.meta(PayloadType.TEXT, true, original.length + 1, compressed.length,
                1, "UTF-8", null, compressed);

        QrTransferSession.FeedResult result = session.accept(frame);

        assertEquals(QrTransferSession.Status.ERROR, result.status());
        assertTrue(result.message().contains("r="));
    }

    @Test
    void failsWhenZstdStreamIsInvalid() {
        QrTransferSession session = new QrTransferSession();
        byte[] bogus = "not zstd".getBytes(StandardCharsets.UTF_8);
        byte[] frame = TestFrames.meta(PayloadType.TEXT, true, bogus.length, bogus.length,
                1, "UTF-8", null, bogus);

        QrTransferSession.FeedResult result = session.accept(frame);

        assertEquals(QrTransferSession.Status.ERROR, result.status());
        assertTrue(result.message().contains("zstd"));
    }

    @Test
    void reportsProgressUntilAllFramesArrive() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "abcdef".getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 3);

        session.accept(TestFrames.meta(PayloadType.TEXT, true, original.length, compressed.length,
                3, "UTF-8", null, new byte[0]));
        session.accept(TestFrames.data(1, 3, parts[0]));
        QrTransferSession.FeedResult result = session.accept(TestFrames.data(2, 3, parts[1]));

        assertEquals(QrTransferSession.Status.PROGRESS, result.status());
        assertEquals(2, result.receivedFrames());
        assertEquals(3, result.totalFrames());
    }

    @Test
    void buffersDataFramesBeforeMeta() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "buffered-before-meta".getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 3);

        QrTransferSession.FeedResult earlySecond = session.accept(TestFrames.data(2, 3, parts[1]));
        assertEquals(QrTransferSession.Status.IGNORED, earlySecond.status());
        assertEquals(1, earlySecond.receivedFrames());
        QrTransferSession.FeedResult earlyFirst = session.accept(TestFrames.data(1, 3, parts[0]));
        assertEquals(2, earlyFirst.receivedFrames());

        QrTransferSession.FeedResult meta = session.accept(TestFrames.meta(
                PayloadType.TEXT, true, original.length, compressed.length, 3,
                "UTF-8", null, new byte[0]));
        assertEquals(QrTransferSession.Status.PROGRESS, meta.status());
        assertEquals(2, meta.receivedFrames());

        QrTransferSession.FeedResult completed = session.accept(TestFrames.data(3, 3, parts[2]));
        assertEquals(QrTransferSession.Status.COMPLETE, completed.status());
        assertEquals("buffered-before-meta", completed.payload().text());
    }

    @Test
    void completesOnMetaWhenAllDataWasBuffered() {
        QrTransferSession session = new QrTransferSession();
        byte[] original = "all-before-meta".getBytes(StandardCharsets.UTF_8);
        byte[] compressed = Zstd.compress(original);
        byte[][] parts = TestFrames.split(compressed, 2);

        session.accept(TestFrames.data(1, 2, parts[0]));
        session.accept(TestFrames.data(2, 2, parts[1]));

        QrTransferSession.FeedResult result = session.accept(TestFrames.meta(
                PayloadType.TEXT, true, original.length, compressed.length, 2,
                "UTF-8", null, new byte[0]));

        assertEquals(QrTransferSession.Status.COMPLETE, result.status());
        assertEquals("all-before-meta", result.payload().text());
    }

    @Test
    void ignoresDataFrameBeforeMeta() {
        QrTransferSession session = new QrTransferSession();

        QrTransferSession.FeedResult result = session.accept(
                TestFrames.data(1, 2, new byte[]{1}));

        assertEquals(QrTransferSession.Status.IGNORED, result.status());
    }

    @Test
    void newMetaResetsPreviousTransfer() {
        QrTransferSession session = new QrTransferSession();
        session.accept(TestFrames.meta(PayloadType.TEXT, false, 10, 10, 3,
                "UTF-8", null, new byte[0]));
        session.accept(TestFrames.data(1, 3, new byte[]{1}));

        QrTransferSession.FeedResult result = session.accept(
                TestFrames.meta(PayloadType.TEXT, false, 10, 10, 2,
                        "UTF-8", null, new byte[0]));

        assertEquals(QrTransferSession.Status.PROGRESS, result.status());
        assertEquals(0, result.receivedFrames());
        assertEquals(2, result.totalFrames());
    }
}

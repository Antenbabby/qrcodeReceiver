package com.lxy.qrcodereceiver.protocol;

import com.lxy.qrcodereceiver.TestFrames;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameParserTest {

    @Test
    void parsesSingleFrameMetaWithPayload() {
        byte[] payload = "hello".getBytes(StandardCharsets.ISO_8859_1);
        byte[] frame = TestFrames.meta(PayloadType.TEXT, false, 5, 5, 1, "UTF-8", null, payload);

        Frame parsed = FrameParser.parse(frame);

        MetaFrame meta = assertInstanceOf(MetaFrame.class, parsed);
        assertEquals(PayloadType.TEXT, meta.type());
        assertFalse(meta.zstd());
        assertEquals(1, meta.totalFrames());
        assertEquals(5, meta.originalLength());
        assertEquals(5, meta.compressedLength());
        assertEquals(StandardCharsets.UTF_8, meta.charset());
        assertNull(meta.fileName());
        assertArrayEquals(payload, meta.payload());
    }

    @Test
    void parsesMetaWithoutNewlineUsingTrailingZ() {
        byte[] header = "M|t=text|zstd=0|r=5|z=5|n=1".getBytes(StandardCharsets.ISO_8859_1);
        byte[] payload = "hello".getBytes(StandardCharsets.ISO_8859_1);

        MetaFrame meta = assertInstanceOf(MetaFrame.class,
                FrameParser.parse(TestFrames.concat(header, payload)));

        assertArrayEquals(payload, meta.payload());
    }

    @Test
    void parsesMultiFrameMetaWithoutPayload() {
        byte[] frame = TestFrames.meta(PayloadType.FILE, true, 100, 50, 3,
                "UTF-8", "报告.pdf", new byte[0]);

        MetaFrame meta = assertInstanceOf(MetaFrame.class, FrameParser.parse(frame));

        assertEquals(PayloadType.FILE, meta.type());
        assertEquals(3, meta.totalFrames());
        assertEquals("报告.pdf", meta.fileName());
        assertEquals(0, meta.payload().length);
    }

    @Test
    void parsesDataFramePayloadContainingSeparator() {
        byte[] payload = "a|b|c".getBytes(StandardCharsets.ISO_8859_1);

        DataFrame data = assertInstanceOf(DataFrame.class,
                FrameParser.parse(TestFrames.data(2, 3, payload)));

        assertEquals(2, data.sequence());
        assertEquals(3, data.total());
        assertArrayEquals(payload, data.payload());
    }

    @Test
    void rejectsUnknownPrefix() {
        Frame parsed = FrameParser.parse("XYZ".getBytes(StandardCharsets.ISO_8859_1));

        assertInstanceOf(InvalidFrame.class, parsed);
    }

    @Test
    void rejectsMetaWithoutFrameCount() {
        Frame parsed = FrameParser.parse(
                "M|t=text|zstd=0|r=1|z=1\nx".getBytes(StandardCharsets.ISO_8859_1));

        assertInstanceOf(InvalidFrame.class, parsed);
    }

    @Test
    void rejectsOutOfRangeSequence() {
        Frame parsed = FrameParser.parse(TestFrames.data(4, 3, new byte[]{1}));

        assertInstanceOf(InvalidFrame.class, parsed);
    }

    @Test
    void recognizesFramePrefixes() {
        assertTrue(FrameParser.hasFramePrefix(new byte[]{'M'}));
        assertTrue(FrameParser.hasFramePrefix(new byte[]{'D', '|'}));
        assertFalse(FrameParser.hasFramePrefix(new byte[]{'X'}));
        assertFalse(FrameParser.hasFramePrefix(new byte[0]));
    }
}

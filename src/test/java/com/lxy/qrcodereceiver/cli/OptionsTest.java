package com.lxy.qrcodereceiver.cli;

import org.junit.jupiter.api.Test;

import java.awt.Rectangle;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OptionsTest {

    @Test
    void usesDefaults() {
        Options options = Options.parse(new String[0]);

        assertEquals(Path.of("received"), options.outputDir());
        assertEquals(800, options.intervalMs());
        assertTrue(options.hotkeys());
        assertFalse(options.once());
        assertTrue(options.images().isEmpty());
    }

    @Test
    void parsesAllOptions() {
        Options options = Options.parse(new String[]{
                "--out", "out", "--interval", "500", "--region", "10,20,300,400",
                "--once", "--no-hotkey", "--image", "a.png", "--image=b.png"
        });

        assertEquals(Path.of("out"), options.outputDir());
        assertEquals(500, options.intervalMs());
        assertEquals(new Rectangle(10, 20, 300, 400), options.region());
        assertTrue(options.once());
        assertFalse(options.hotkeys());
        assertEquals(2, options.images().size());
    }

    @Test
    void rejectsUnknownOption() {
        assertThrows(IllegalArgumentException.class, () -> Options.parse(new String[]{"--nope"}));
    }

    @Test
    void rejectsInvalidInterval() {
        assertThrows(IllegalArgumentException.class,
                () -> Options.parse(new String[]{"--interval", "10"}));
    }

    @Test
    void rejectsInvalidRegion() {
        assertThrows(IllegalArgumentException.class,
                () -> Options.parse(new String[]{"--region", "1,2,0,4"}));
    }
}

package com.myapp.myapplication.core.ai;

import org.junit.Test;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Checks the four packaged atlases from their real bytes: a JPEG header gives the pixel size, so a
 * truncated or wrongly sized atlas fails here without needing a device. Panel-level blank/duplicate
 * detection needs a decoder and lives in tools/verify_scene_art.py, whose report ships with the
 * acceptance evidence.
 */
public class SceneArtAssetTest {

    private static final File RAW = new File("src/main/res/raw");

    private static int[] jpegSize(File file) throws Exception {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            if (in.readUnsignedByte() != 0xFF || in.readUnsignedByte() != 0xD8) return null;
            while (true) {
                int marker = in.readUnsignedByte();
                if (marker != 0xFF) continue;
                int type;
                do { type = in.readUnsignedByte(); } while (type == 0xFF);
                if (type == 0xD8 || type == 0xD9) continue;
                int length = in.readUnsignedShort();
                boolean sof = type >= 0xC0 && type <= 0xCF && type != 0xC4 && type != 0xC8 && type != 0xCC;
                if (sof) {
                    in.readUnsignedByte();                       // precision
                    int height = in.readUnsignedShort();
                    int width = in.readUnsignedShort();
                    return new int[]{width, height};
                }
                in.skipBytes(length - 2);
            }
        }
    }

    @Test public void fourAtlasesAreRealJpegsOfA4x4Grid() throws Exception {
        for (int sheet = 0; sheet < 4; sheet++) {
            File file = new File(RAW, "lesson_art_" + sheet + ".jpg");
            assertTrue("missing " + file.getName(), file.isFile());
            assertTrue(file.getName() + " is suspiciously small: " + file.length(),
                    file.length() > 200_000);
            int[] size = jpegSize(file);
            assertTrue(file.getName() + " has no JPEG frame header", size != null);
            assertTrue(file.getName() + " width " + size[0], size[0] >= 800);
            assertTrue(file.getName() + " height " + size[1], size[1] >= 800);
            assertEquals(file.getName() + " must split into 4 columns", 0, size[0] % 4);
            assertEquals(file.getName() + " must split into 4 rows", 0, size[1] % 4);
        }
    }
}
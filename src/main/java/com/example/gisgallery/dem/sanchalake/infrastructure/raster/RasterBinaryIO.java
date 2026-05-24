package com.example.gisgallery.dem.sanchalake.infrastructure.raster;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * @author clpz299
 */
public class RasterBinaryIO {

    public static float[] readF32LittleEndian(Path file) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (bytes.length % 4 != 0) {
                throw new IllegalStateException("Invalid f32 file size: " + bytes.length);
            }
            ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            float[] out = new float[bytes.length / 4];
            for (int i = 0; i < out.length; i++) {
                out[i] = buf.getFloat();
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Read f32 failed: " + e.getMessage(), e);
        }
    }

    public static byte[] readU8(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (Exception e) {
            throw new IllegalStateException("Read u8 failed: " + e.getMessage(), e);
        }
    }

    public static void writeU8(Path file, byte[] data) {
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, data);
        } catch (Exception e) {
            throw new IllegalStateException("Write u8 failed: " + e.getMessage(), e);
        }
    }
}


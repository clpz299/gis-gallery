package com.example.gisgallery.dem.sanchalake.infrastructure.raster;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

/**
 * @author clpz299
 */
public class FlowmapPngCodec {

    public static float[] decodeUv(Path png, int width, int height) {
        try {
            BufferedImage img = ImageIO.read(png.toFile());
            if (img == null) throw new IllegalStateException("Cannot decode png: " + png);
            if (img.getWidth() != width || img.getHeight() != height) {
                throw new IllegalStateException("Flowmap size mismatch: expected " + width + "x" + height + ", got " + img.getWidth() + "x" + img.getHeight());
            }
            float[] out = new float[width * height * 2];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int rgb = img.getRGB(x, y);
                    int r = (rgb >> 16) & 0xFF;
                    int g = (rgb >> 8) & 0xFF;
                    out[(y * width + x) * 2] = (r / 255.0f) * 2.0f - 1.0f;
                    out[(y * width + x) * 2 + 1] = (g / 255.0f) * 2.0f - 1.0f;
                }
            }
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Decode flowmap failed: " + e.getMessage(), e);
        }
    }
}


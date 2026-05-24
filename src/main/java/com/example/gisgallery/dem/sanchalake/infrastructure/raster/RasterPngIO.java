package com.example.gisgallery.dem.sanchalake.infrastructure.raster;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * @author clpz299
 */
public class RasterPngIO {

    public static void writeHeightmapRgPng(Path png, float[] dem, float min, float max, int width, int height) {
        try {
            Files.createDirectories(png.getParent());
            BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            float inv = 1.0f / (max - min);
            for (int i = 0; i < dem.length; i++) {
                float v = dem[i];
                int q;
                if (!Float.isFinite(v)) {
                    q = 0;
                } else {
                    float t = (v - min) * inv;
                    if (t < 0) t = 0;
                    if (t > 1) t = 1;
                    q = Math.round(t * 65535.0f);
                }
                int hi = (q >> 8) & 0xFF;
                int lo = q & 0xFF;
                int rgb = (hi << 16) | (lo << 8);
                img.setRGB(i % width, i / width, rgb);
            }
            ImageIO.write(img, "png", png.toFile());
        } catch (Exception e) {
            throw new IllegalStateException("Write heightmap png failed: " + e.getMessage(), e);
        }
    }

    public static void writeFlowmapRgPng(Path png, float[] u, float[] v, int width, int height) {
        if (u.length != v.length || u.length != width * height) {
            throw new IllegalArgumentException("Flow array size mismatch");
        }
        try {
            Files.createDirectories(png.getParent());
            BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            for (int i = 0; i < u.length; i++) {
                float fx = u[i];
                float fy = v[i];
                if (!Float.isFinite(fx)) fx = 0;
                if (!Float.isFinite(fy)) fy = 0;
                int r = floatToU8Signed(fx);
                int g = floatToU8Signed(fy);
                int rgb = (r << 16) | (g << 8);
                img.setRGB(i % width, i / width, rgb);
            }
            ImageIO.write(img, "png", png.toFile());
        } catch (Exception e) {
            throw new IllegalStateException("Write flowmap png failed: " + e.getMessage(), e);
        }
    }

    public static boolean[] readMaskAlpha(Path png, int width, int height) {
        try {
            BufferedImage img = ImageIO.read(png.toFile());
            if (img == null) throw new IllegalStateException("Cannot decode png: " + png);
            if (img.getWidth() != width || img.getHeight() != height) {
                throw new IllegalStateException("Mask size mismatch: expected " + width + "x" + height + ", got " + img.getWidth() + "x" + img.getHeight());
            }
            boolean[] mask = new boolean[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = img.getRGB(x, y);
                    int a = (argb >>> 24) & 0xFF;
                    mask[y * width + x] = a >= 128;
                }
            }
            return mask;
        } catch (Exception e) {
            throw new IllegalStateException("Read mask failed: " + e.getMessage(), e);
        }
    }

    public static void writeScalarR8Png(Path png, float[] scalar01, int width, int height) {
        if (scalar01.length != width * height) {
            throw new IllegalArgumentException("scalar size mismatch");
        }
        try {
            Files.createDirectories(png.getParent());
            BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < scalar01.length; i++) {
                float t = scalar01[i];
                if (!Float.isFinite(t)) t = 0;
                if (t < 0) t = 0;
                if (t > 1) t = 1;
                int r = Math.round(t * 255.0f) & 0xFF;
                int argb = (0xFF << 24) | (r << 16);
                img.setRGB(i % width, i / width, argb);
            }
            ImageIO.write(img, "png", png.toFile());
        } catch (Exception e) {
            throw new IllegalStateException("Write scalar png failed: " + e.getMessage(), e);
        }
    }

    private static int floatToU8Signed(float v) {
        float t = (v + 1.0f) * 0.5f;
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        return Math.round(t * 255.0f) & 0xFF;
    }
}

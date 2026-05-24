package com.example.gisgallery.dem.sanchalake;

import com.example.gisgallery.dem.sanchalake.infrastructure.raster.RasterPngIO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

class RasterPngIOTest {

    @Test
    void writes_heightmap_rg_encoding() throws Exception {
        float[] dem = new float[]{
                0f, 100f,
                50f, Float.NaN
        };
        Path tmp = Files.createTempFile("heightmap_", ".png");
        try {
            RasterPngIO.writeHeightmapRgPng(tmp, dem, 0f, 100f, 2, 2);
            BufferedImage img = ImageIO.read(tmp.toFile());
            Assertions.assertNotNull(img);

            int rgb00 = img.getRGB(0, 0);
            int r00 = (rgb00 >> 16) & 0xFF;
            int g00 = (rgb00 >> 8) & 0xFF;
            Assertions.assertEquals(0, r00);
            Assertions.assertEquals(0, g00);

            int rgb10 = img.getRGB(1, 0);
            int r10 = (rgb10 >> 16) & 0xFF;
            int g10 = (rgb10 >> 8) & 0xFF;
            Assertions.assertEquals(0xFF, r10);
            Assertions.assertEquals(0xFF, g10);

            int rgb01 = img.getRGB(0, 1);
            int r01 = (rgb01 >> 16) & 0xFF;
            int g01 = (rgb01 >> 8) & 0xFF;
            Assertions.assertEquals(0x80, r01);
            Assertions.assertEquals(0x00, g01);

            int rgb11 = img.getRGB(1, 1);
            int r11 = (rgb11 >> 16) & 0xFF;
            int g11 = (rgb11 >> 8) & 0xFF;
            Assertions.assertEquals(0, r11);
            Assertions.assertEquals(0, g11);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}

package com.example.gisgallery.dem.sanchalake;

import com.example.gisgallery.dem.sanchalake.application.compute.D8Flow;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class D8FlowTest {

    @Test
    void d8_picks_steepest_descent() {
        int w = 3;
        int h = 3;
        float[] dem = new float[]{
                9, 8, 7,
                6, 5, 4,
                3, 2, 1
        };
        boolean[] mask = new boolean[w * h];
        for (int i = 0; i < mask.length; i++) mask[i] = true;

        D8Flow.Result r = D8Flow.compute(dem, mask, w, h);

        int centerIdx = 1 * w + 1;
        int dir = r.dir()[centerIdx] & 0xFF;
        Assertions.assertEquals(1, dir);

        float ux = r.u()[centerIdx];
        float vy = r.v()[centerIdx];
        Assertions.assertTrue(ux > 0.6f);
        Assertions.assertTrue(vy < -0.6f);
    }
}


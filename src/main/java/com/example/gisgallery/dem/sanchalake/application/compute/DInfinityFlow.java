package com.example.gisgallery.dem.sanchalake.application.compute;

/**
 * @author clpz299
 */
public class DInfinityFlow {

    public record Result(float[] u, float[] v) {
    }

    public static Result compute(float[] dem, boolean[] mask, int w, int h, float cellSize) {
        float[] u = new float[w * h];
        float[] v = new float[w * h];

        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int idx = y * w + x;
                if (mask != null && !mask[idx]) {
                    u[idx] = 0;
                    v[idx] = 0;
                    continue;
                }
                float z = dem[idx];
                if (!Float.isFinite(z)) {
                    u[idx] = 0;
                    v[idx] = 0;
                    continue;
                }

                int xm1 = Math.max(0, x - 1);
                int xp1 = Math.min(w - 1, x + 1);
                int ym1 = Math.max(0, y - 1);
                int yp1 = Math.min(h - 1, y + 1);

                float zx1 = dem[y * w + xp1];
                float zx0 = dem[y * w + xm1];
                float zy1 = dem[ym1 * w + x];
                float zy0 = dem[yp1 * w + x];

                if (!Float.isFinite(zx1) || !Float.isFinite(zx0) || !Float.isFinite(zy1) || !Float.isFinite(zy0)) {
                    u[idx] = 0;
                    v[idx] = 0;
                    continue;
                }

                float dzdx = (zx1 - zx0) / (2.0f * cellSize);
                float dzdy = (zy1 - zy0) / (2.0f * cellSize);

                float fx = -dzdx;
                float fy = -dzdy;
                float len = (float) Math.sqrt(fx * fx + fy * fy);
                if (len > 1e-6f) {
                    fx /= len;
                    fy /= len;
                } else {
                    fx = 0;
                    fy = 0;
                }

                u[idx] = fx;
                v[idx] = fy;
            }
        }
        return new Result(u, v);
    }
}


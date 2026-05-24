package com.example.gisgallery.dem.sanchalake.application.compute;

/**
 * @author clpz299
 */
public class D8Flow {

    private static final int[] DX8 = new int[]{1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] DY8 = new int[]{0, 1, 1, 1, 0, -1, -1, -1};

    public static Result compute(float[] dem, boolean[] mask, int width, int height) {
        if (dem.length != width * height) throw new IllegalArgumentException("dem size mismatch");
        if (mask.length != width * height) throw new IllegalArgumentException("mask size mismatch");

        byte[] dir = new byte[width * height];
        float[] u = new float[width * height];
        float[] v = new float[width * height];

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int idx = y * width + x;
                if (!mask[idx] || !Float.isFinite(dem[idx])) {
                    dir[idx] = (byte) 255;
                    u[idx] = 0;
                    v[idx] = 0;
                    continue;
                }
                float z = dem[idx];
                int bestK = -1;
                float bestDz = 0f;
                for (int k = 0; k < 8; k++) {
                    int nx = x + DX8[k];
                    int ny = y + DY8[k];
                    if (nx < 0 || nx >= width || ny < 0 || ny >= height) continue;
                    int nidx = ny * width + nx;
                    if (!mask[nidx] || !Float.isFinite(dem[nidx])) continue;
                    float dz = z - dem[nidx];
                    if (dz > bestDz) {
                        bestDz = dz;
                        bestK = k;
                    }
                }

                if (bestK < 0) {
                    dir[idx] = (byte) 255;
                    u[idx] = 0;
                    v[idx] = 0;
                } else {
                    dir[idx] = (byte) bestK;
                    float fx = DX8[bestK];
                    float fy = -DY8[bestK];
                    float len = (float) Math.sqrt(fx * fx + fy * fy);
                    u[idx] = fx / len;
                    v[idx] = fy / len;
                }
            }
        }

        return new Result(dir, u, v);
    }

    public record Result(byte[] dir, float[] u, float[] v) {
    }
}


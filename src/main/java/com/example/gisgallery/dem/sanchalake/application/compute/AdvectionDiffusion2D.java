package com.example.gisgallery.dem.sanchalake.application.compute;

/**
 * @author clpz299
 */
public class AdvectionDiffusion2D {

    public static void step(
            float[] c,
            float[] cNext,
            boolean[] mask,
            float[] u,
            float[] v,
            int width,
            int height,
            float dx,
            float dt,
            float diffusion,
            float decay,
            float[] sourceRate
    ) {
        float invDx = 1.0f / dx;
        float invDx2 = invDx * invDx;

        for (int y = 0; y < height; y++) {
            int y0 = Math.max(0, y - 1);
            int y1 = Math.min(height - 1, y + 1);
            for (int x = 0; x < width; x++) {
                int x0 = Math.max(0, x - 1);
                int x1 = Math.min(width - 1, x + 1);
                int i = y * width + x;
                if (!mask[i]) {
                    cNext[i] = 0;
                    continue;
                }

                float ci = c[i];
                float ui = u[i];
                float vi = v[i];

                float cxm = c[y * width + x0];
                float cxp = c[y * width + x1];
                float cym = c[y0 * width + x];
                float cyp = c[y1 * width + x];

                float dcdx = ui >= 0 ? (ci - cxm) * invDx : (cxp - ci) * invDx;
                float dcdy = vi >= 0 ? (ci - cym) * invDx : (cyp - ci) * invDx;

                float lap = (cxm + cxp + cym + cyp - 4.0f * ci) * invDx2;

                float src = sourceRate == null ? 0 : sourceRate[i];
                float next = ci
                        - dt * (ui * dcdx + vi * dcdy)
                        + dt * (diffusion * lap)
                        - dt * (decay * ci)
                        + dt * src;
                if (next < 0) next = 0;
                cNext[i] = next;
            }
        }
    }
}


package com.example.gisgallery.dem.sanchalake.application.service;

import com.example.gisgallery.dem.sanchalake.application.compute.AdvectionDiffusion2D;
import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.GridSpec;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeFiles;
import com.example.gisgallery.dem.sanchalake.infrastructure.raster.FlowmapPngCodec;
import com.example.gisgallery.dem.sanchalake.infrastructure.raster.RasterPngIO;
import org.geotools.referencing.CRS;
import org.opengis.referencing.crs.CoordinateReferenceSystem;
import org.opengis.referencing.operation.MathTransform;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * @author clpz299
 */
@Service
public class SanchalakePollutionService {

    private final SanchalakeProperties properties;
    private final GridSpecFactory gridSpecFactory;
    private final SanchalakeScenarioFactory scenarioFactory;

    public SanchalakePollutionService(SanchalakeProperties properties, GridSpecFactory gridSpecFactory, SanchalakeScenarioFactory scenarioFactory) {
        this.properties = properties;
        this.gridSpecFactory = gridSpecFactory;
        this.scenarioFactory = scenarioFactory;
    }

    public Result runSimulation(Map<String, Object> req, FrameCallback callback) {
        return runSimulation(req, callback, null);
    }

    public Result runSimulation(Map<String, Object> req, FrameCallback callback, double[] bbox4326OrNull) {
        try {
            var scenario = scenarioFactory.create(properties, bbox4326OrNull);
            GridSpec grid = scenario.grid();
            SanchalakeFiles files = scenario.files();

            int w = grid.getWidth();
            int h = grid.getHeight();
            boolean[] mask = RasterPngIO.readMaskAlpha(files.maskPng(), w, h);

            Path flowPath = (Boolean.TRUE.equals(req.get("useEnhancedFlow")) && Files.exists(files.flowmapEnhancedPng()))
                    ? files.flowmapEnhancedPng()
                    : files.flowmapPng();
            float[] uv = FlowmapPngCodec.decodeUv(flowPath, w, h);
            float[] u = new float[w * h];
            float[] v = new float[w * h];
            for (int i = 0; i < u.length; i++) {
                u[i] = uv[i * 2];
                v[i] = uv[i * 2 + 1];
            }

            int steps = req.get("steps") instanceof Number n ? Math.max(1, n.intValue()) : 240;
            float dt = req.get("dtSeconds") instanceof Number n ? n.floatValue() : 30.0f;
            float diffusion = req.get("diffusion") instanceof Number n ? n.floatValue() : 0.35f;
            float decay = req.get("decay") instanceof Number n ? n.floatValue() : 0.0f;
            int frameStride = req.get("frameStride") instanceof Number n ? Math.max(1, n.intValue()) : 4;

            float[] source = buildSourceRate(req, grid, mask);

            float[] c = new float[w * h];
            float[] cNext = new float[w * h];

            String simId = UUID.randomUUID().toString();
            Path simDir = scenario.root().resolve("sim").resolve(simId);
            Files.createDirectories(simDir);
            if (callback != null) {
                callback.onStart(simId, simDir);
            }

            List<String> frameFiles = new ArrayList<>();

            int frameIdx = 0;
            writeFrame(simId, simDir, frameIdx, c, mask, w, h, callback, frameFiles);
            frameIdx++;

            for (int t = 1; t <= steps; t++) {
                AdvectionDiffusion2D.step(c, cNext, mask, u, v, w, h, (float) grid.getCellSize(), dt, diffusion, decay, source);
                float[] tmp = c;
                c = cNext;
                cNext = tmp;

                if (t % frameStride == 0) {
                    writeFrame(simId, simDir, frameIdx, c, mask, w, h, callback, frameFiles);
                    frameIdx++;
                }
            }

            java.util.Map<String, Object> meta = java.util.Map.ofEntries(
                    java.util.Map.entry("simId", simId),
                    java.util.Map.entry("generatedAt", Instant.now().toString()),
                    java.util.Map.entry("width", w),
                    java.util.Map.entry("height", h),
                    java.util.Map.entry("cellSize", grid.getCellSize()),
                    java.util.Map.entry("crs", grid.getCrs()),
                    java.util.Map.entry("steps", steps),
                    java.util.Map.entry("dtSeconds", dt),
                    java.util.Map.entry("diffusion", diffusion),
                    java.util.Map.entry("decay", decay),
                    java.util.Map.entry("frameStride", frameStride),
                    java.util.Map.entry("flowmapUsed", flowPath.getFileName().toString()),
                    java.util.Map.entry("frames", frameFiles)
            );
            new com.fasterxml.jackson.databind.ObjectMapper().writerWithDefaultPrettyPrinter()
                    .writeValue(simDir.resolve("sim_meta.json").toFile(), meta);

            return new Result(simId, frameIdx, simDir);
        } catch (Exception e) {
            throw new IllegalStateException("Pollution simulation failed: " + e.getMessage(), e);
        }
    }

    private void writeFrame(String simId, Path simDir, int frameIdx, float[] c, boolean[] mask, int w, int h, FrameCallback callback, List<String> frameFiles) {
        float max = 0;
        for (int i = 0; i < c.length; i++) {
            if (!mask[i]) continue;
            float v = c[i];
            if (Float.isFinite(v) && v > max) max = v;
        }
        float inv = max > 0 ? 1.0f / max : 0;
        float[] n = new float[c.length];
        for (int i = 0; i < c.length; i++) {
            n[i] = mask[i] ? (c[i] * inv) : 0;
        }
        Path p = simDir.resolve(String.format("frame_%04d.png", frameIdx));
        RasterPngIO.writeScalarR8Png(p, n, w, h);
        frameFiles.add(p.getFileName().toString());
        if (callback != null) callback.onFrame(simId, frameIdx, p);
    }

    private float[] buildSourceRate(Map<String, Object> req, GridSpec grid, boolean[] mask) throws Exception {
        int w = grid.getWidth();
        int h = grid.getHeight();
        float[] src = new float[w * h];

        Object sourcesObj = req.get("sources");
        if (!(sourcesObj instanceof List<?> list) || list.isEmpty()) {
            return src;
        }

        CoordinateReferenceSystem srcCrs = CRS.decode("EPSG:4326", true);
        CoordinateReferenceSystem dstCrs = CRS.decode(properties.getTargetCrs(), true);
        MathTransform toDst = CRS.findMathTransform(srcCrs, dstCrs, true);

        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m)) continue;
            Object lonObj = m.get("lon");
            Object latObj = m.get("lat");
            Object rateObj = m.get("rate");
            if (!(lonObj instanceof Number) || !(latObj instanceof Number)) continue;
            float rate = rateObj instanceof Number n ? n.floatValue() : 1.0f;

            double[] srcXY = new double[]{((Number) lonObj).doubleValue(), ((Number) latObj).doubleValue()};
            double[] dstXY = new double[2];
            toDst.transform(srcXY, 0, dstXY, 0, 1);

            int x = (int) Math.floor((dstXY[0] - grid.getMinX()) / grid.getCellSize());
            int y = (int) Math.floor((grid.getMaxY() - dstXY[1]) / grid.getCellSize());
            if (x < 0 || x >= w || y < 0 || y >= h) continue;
            int idx = y * w + x;
            if (!mask[idx]) continue;
            src[idx] += rate;
        }
        return src;
    }

    public record Result(String simId, int frameCount, Path simDir) {
    }

    public interface FrameCallback {
        default void onStart(String simId, Path simDir) {
        }

        void onFrame(String simId, int frameIndex, Path framePath);
    }
}

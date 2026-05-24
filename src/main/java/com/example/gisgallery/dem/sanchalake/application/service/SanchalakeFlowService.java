package com.example.gisgallery.dem.sanchalake.application.service;

import com.example.gisgallery.dem.sanchalake.application.compute.D8Flow;
import com.example.gisgallery.dem.sanchalake.application.compute.DInfinityFlow;
import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.GridSpec;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeFiles;
import com.example.gisgallery.dem.sanchalake.infrastructure.raster.FlowmapPngCodec;
import com.example.gisgallery.dem.sanchalake.infrastructure.raster.RasterBinaryIO;
import com.example.gisgallery.dem.sanchalake.infrastructure.raster.RasterPngIO;
import org.geotools.referencing.CRS;
import org.opengis.referencing.crs.CoordinateReferenceSystem;
import org.opengis.referencing.operation.MathTransform;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/**
 * @author clpz299
 */
@Service
public class SanchalakeFlowService {

    private final SanchalakeProperties properties;
    private final GridSpecFactory gridSpecFactory;
    private final SanchalakeScenarioFactory scenarioFactory;

    public SanchalakeFlowService(SanchalakeProperties properties, GridSpecFactory gridSpecFactory, SanchalakeScenarioFactory scenarioFactory) {
        this.properties = properties;
        this.gridSpecFactory = gridSpecFactory;
        this.scenarioFactory = scenarioFactory;
    }

    public Map<String, Object> step3ComputeD8Flow() {
        return step3ComputeFlow("D8", null);
    }

    public Map<String, Object> step3ComputeD8Flow(double[] bbox4326OrNull) {
        return step3ComputeFlow("D8", bbox4326OrNull);
    }

    public Map<String, Object> step3ComputeFlow(String model, double[] bbox4326OrNull) {
        try {
            var scenario = scenarioFactory.create(properties, bbox4326OrNull);
            GridSpec grid = scenario.grid();
            SanchalakeFiles files = scenario.files();
            Files.createDirectories(files.processedDir());

            String m = model == null ? "D8" : model.trim().toUpperCase();
            if ("DINF".equals(m) || "D_INFINITY".equals(m) || "DINFINITY".equals(m)) {
                if (Files.exists(files.flowmapDinfPng())) {
                    return Map.of(
                            "scenarioId", scenario.scenarioId(),
                            "bbox4326", scenario.bbox4326(),
                            "model", "DINF",
                            "flowmapPng", files.flowmapDinfPng().toAbsolutePath().toString()
                    );
                }
                float[] dem = RasterBinaryIO.readF32LittleEndian(files.demF32());
                boolean[] mask = RasterPngIO.readMaskAlpha(files.maskPng(), grid.getWidth(), grid.getHeight());
                int w = grid.getWidth();
                int h = grid.getHeight();
                DInfinityFlow.Result r = DInfinityFlow.compute(dem, mask, w, h, (float) grid.getCellSize());
                RasterPngIO.writeFlowmapRgPng(files.flowmapDinfPng(), r.u(), r.v(), w, h);
                return Map.of(
                        "scenarioId", scenario.scenarioId(),
                        "bbox4326", scenario.bbox4326(),
                        "model", "DINF",
                        "flowmapPng", files.flowmapDinfPng().toAbsolutePath().toString()
                );
            }

            if (Files.exists(files.flowDirU8()) && Files.exists(files.flowmapPng())) {
                return Map.of(
                        "scenarioId", scenario.scenarioId(),
                        "bbox4326", scenario.bbox4326(),
                        "model", "D8",
                        "flowDirU8", files.flowDirU8().toAbsolutePath().toString(),
                        "flowmapPng", files.flowmapPng().toAbsolutePath().toString()
                );
            }

            float[] dem = RasterBinaryIO.readF32LittleEndian(files.demF32());
            boolean[] mask = RasterPngIO.readMaskAlpha(files.maskPng(), grid.getWidth(), grid.getHeight());

            int w = grid.getWidth();
            int h = grid.getHeight();
            D8Flow.Result r = D8Flow.compute(dem, mask, w, h);

            RasterBinaryIO.writeU8(files.flowDirU8(), r.dir());
            RasterPngIO.writeFlowmapRgPng(files.flowmapPng(), r.u(), r.v(), w, h);

            return Map.of(
                    "scenarioId", scenario.scenarioId(),
                    "bbox4326", scenario.bbox4326(),
                    "model", "D8",
                    "flowDirU8", files.flowDirU8().toAbsolutePath().toString(),
                    "flowmapPng", files.flowmapPng().toAbsolutePath().toString()
            );
        } catch (Exception e) {
            throw new IllegalStateException("Step3 failed: " + e.getMessage(), e);
        }
    }

    public Map<String, Object> step4EnhanceFlow(List<Map<String, Object>> inlets, List<Map<String, Object>> outlets, double sigmaMeters, double weight, double blend) {
        return step4EnhanceFlow(inlets, outlets, sigmaMeters, weight, blend, null);
    }

    public Map<String, Object> step4EnhanceFlow(List<Map<String, Object>> inlets, List<Map<String, Object>> outlets, double sigmaMeters, double weight, double blend, double[] bbox4326OrNull) {
        try {
            var scenario = scenarioFactory.create(properties, bbox4326OrNull);
            GridSpec grid = scenario.grid();
            SanchalakeFiles files = scenario.files();

            boolean[] mask = RasterPngIO.readMaskAlpha(files.maskPng(), grid.getWidth(), grid.getHeight());
            int w = grid.getWidth();
            int h = grid.getHeight();

            float[] u0v0 = FlowmapPngCodec.decodeUv(files.flowmapPng(), w, h);
            float[] u0 = new float[w * h];
            float[] v0 = new float[w * h];
            for (int i = 0; i < u0.length; i++) {
                u0[i] = u0v0[i * 2];
                v0[i] = u0v0[i * 2 + 1];
            }

            CoordinateReferenceSystem src = CRS.decode("EPSG:4326", true);
            CoordinateReferenceSystem dst = CRS.decode(properties.getTargetCrs(), true);
            MathTransform toDst = CRS.findMathTransform(src, dst, true);

            double[][] inletXY = toXY(toDst, inlets);
            double[][] outletXY = toXY(toDst, outlets);

            float[] u = new float[w * h];
            float[] v = new float[w * h];
            double inv2s2 = sigmaMeters > 0 ? 1.0 / (2.0 * sigmaMeters * sigmaMeters) : 0;

            for (int yy = 0; yy < h; yy++) {
                double cy = grid.getMaxY() - (yy + 0.5) * grid.getCellSize();
                for (int xx = 0; xx < w; xx++) {
                    int idx = yy * w + xx;
                    if (!mask[idx]) {
                        u[idx] = 0;
                        v[idx] = 0;
                        continue;
                    }
                    double cx = grid.getMinX() + (xx + 0.5) * grid.getCellSize();

                    double ax = 0;
                    double ay = 0;
                    for (double[] p : inletXY) {
                        if (p == null) continue;
                        double dx = cx - p[0];
                        double dy = cy - p[1];
                        double d2 = dx * dx + dy * dy;
                        double g = inv2s2 > 0 ? Math.exp(-d2 * inv2s2) : 1.0;
                        double len = Math.sqrt(d2) + 1e-6;
                        ax += (dx / len) * g;
                        ay += (dy / len) * g;
                    }
                    for (double[] p : outletXY) {
                        if (p == null) continue;
                        double dx = p[0] - cx;
                        double dy = p[1] - cy;
                        double d2 = dx * dx + dy * dy;
                        double g = inv2s2 > 0 ? Math.exp(-d2 * inv2s2) : 1.0;
                        double len = Math.sqrt(d2) + 1e-6;
                        ax += (dx / len) * g;
                        ay += (dy / len) * g;
                    }

                    float bx = (float) (ax * weight);
                    float by = (float) (ay * weight);
                    float ox = u0[idx];
                    float oy = v0[idx];
                    float nx = (float) ((1.0 - blend) * ox + blend * bx);
                    float ny = (float) ((1.0 - blend) * oy + blend * by);
                    float len = (float) Math.sqrt(nx * nx + ny * ny);
                    if (len > 1e-6f) {
                        nx /= len;
                        ny /= len;
                    } else {
                        nx = 0;
                        ny = 0;
                    }
                    u[idx] = nx;
                    v[idx] = ny;
                }
            }

            RasterPngIO.writeFlowmapRgPng(files.flowmapEnhancedPng(), u, v, w, h);
            return Map.of(
                    "scenarioId", scenario.scenarioId(),
                    "bbox4326", scenario.bbox4326(),
                    "flowmapEnhancedPng", files.flowmapEnhancedPng().toAbsolutePath().toString()
            );
        } catch (Exception e) {
            throw new IllegalStateException("Step4 failed: " + e.getMessage(), e);
        }
    }

    private static double[][] toXY(MathTransform transform, List<Map<String, Object>> points) throws Exception {
        if (points == null || points.isEmpty()) return new double[0][];
        double[][] out = new double[points.size()][];
        for (int i = 0; i < points.size(); i++) {
            Map<String, Object> p = points.get(i);
            if (p == null) continue;
            Object lonObj = p.get("lon");
            Object latObj = p.get("lat");
            if (!(lonObj instanceof Number) || !(latObj instanceof Number)) continue;
            double lon = ((Number) lonObj).doubleValue();
            double lat = ((Number) latObj).doubleValue();
            double[] src = new double[]{lon, lat};
            double[] dst = new double[2];
            transform.transform(src, 0, dst, 0, 1);
            out[i] = dst;
        }
        return out;
    }

}

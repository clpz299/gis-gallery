package com.example.gisgallery.dem.sanchalake.application.service;

import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.GridSpec;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeFiles;
import com.example.gisgallery.dem.sanchalake.infrastructure.osm.OsmMultipolygonLoader;
import com.example.gisgallery.dem.sanchalake.infrastructure.raster.RasterPngIO;
import com.example.gisgallery.dem.stac.infrastructure.StacClient;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacItem;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacSearchRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.geotools.coverage.grid.GridCoverage2D;
import org.geotools.coverage.grid.GridCoordinates2D;
import org.geotools.coverage.grid.GridGeometry2D;
import org.geotools.gce.geotiff.GeoTiffReader;
import org.geotools.geometry.DirectPosition2D;
import org.geotools.referencing.CRS;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.locationtech.jts.geom.prep.PreparedGeometry;
import org.locationtech.jts.geom.prep.PreparedGeometryFactory;
import org.opengis.referencing.crs.CoordinateReferenceSystem;
import org.opengis.referencing.operation.MathTransform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * @author clpz299
 */
@Service
public class SanchalakePreprocessService {

    private static final Logger log = LoggerFactory.getLogger(SanchalakePreprocessService.class);

    private final SanchalakeProperties properties;
    private final GridSpecFactory gridSpecFactory;
    private final SanchalakeScenarioFactory scenarioFactory;
    private final ObjectMapper objectMapper;
    private final StacClient stacClient;

    public SanchalakePreprocessService(
            SanchalakeProperties properties,
            GridSpecFactory gridSpecFactory,
            SanchalakeScenarioFactory scenarioFactory,
            ObjectMapper objectMapper,
            StacClient stacClient
    ) {
        this.properties = properties;
        this.gridSpecFactory = gridSpecFactory;
        this.scenarioFactory = scenarioFactory;
        this.objectMapper = objectMapper;
        this.stacClient = stacClient;
    }

    public Map<String, Object> step1GenerateHeightmap(String localGeoTiffPathOrNull) {
        return step1GenerateHeightmap(localGeoTiffPathOrNull, null);
    }

    public Map<String, Object> step1GenerateHeightmap(String localGeoTiffPathOrNull, double[] bbox4326OrNull) {
        try {
            var scenario = scenarioFactory.create(properties, bbox4326OrNull);
            GridSpec grid = scenario.grid();
            SanchalakeFiles files = scenario.files();
            Files.createDirectories(files.rawDir());
            Files.createDirectories(files.processedDir());

            if (Files.exists(files.demMetaJson()) && Files.exists(files.demF32()) && Files.exists(files.heightmapPng())) {
                @SuppressWarnings("unchecked")
                Map<String, Object> meta = objectMapper.readValue(files.demMetaJson().toFile(), Map.class);
                if (!isSuspiciousDemMeta(meta)) {
                    return Map.of(
                            "grid", meta,
                            "scenarioId", scenario.scenarioId(),
                            "bbox4326", scenario.bbox4326(),
                            "heightmapPng", files.heightmapPng().toAbsolutePath().toString(),
                            "demF32", files.demF32().toAbsolutePath().toString(),
                            "metaJson", files.demMetaJson().toAbsolutePath().toString()
                    );
                }
                log.warn("[sanchalake] step1 cache invalidated because dem meta looks suspicious: scenarioId={} meta={}", scenario.scenarioId(), meta);
            }

            Path demPath;
            if (localGeoTiffPathOrNull != null && !localGeoTiffPathOrNull.isBlank()) {
                demPath = Path.of(localGeoTiffPathOrNull);
            } else {
                demPath = downloadCopernicusDem(files.rawDir(), scenario.bbox4326());
            }

            float[] dem = sampleDemToGrid(demPath, grid);
            float[] minMax = minMaxFinite(dem);
            float min = minMax[0];
            float max = minMax[1];

            writeF32LittleEndian(files.demF32(), dem);
            RasterPngIO.writeHeightmapRgPng(files.heightmapPng(), dem, min, max, grid.getWidth(), grid.getHeight());

            Map<String, Object> meta = Map.ofEntries(
                    Map.entry("crs", grid.getCrs()),
                    Map.entry("minX", grid.getMinX()),
                    Map.entry("minY", grid.getMinY()),
                    Map.entry("maxX", grid.getMaxX()),
                    Map.entry("maxY", grid.getMaxY()),
                    Map.entry("cellSize", grid.getCellSize()),
                    Map.entry("width", grid.getWidth()),
                    Map.entry("height", grid.getHeight()),
                    Map.entry("elevationMin", min),
                    Map.entry("elevationMax", max),
                    Map.entry("sourceGeoTiff", demPath.toAbsolutePath().toString()),
                    Map.entry("generatedAt", Instant.now().toString())
            );
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(files.demMetaJson().toFile(), meta);

            return Map.of(
                    "grid", meta,
                    "scenarioId", scenario.scenarioId(),
                    "bbox4326", scenario.bbox4326(),
                    "heightmapPng", files.heightmapPng().toAbsolutePath().toString(),
                    "demF32", files.demF32().toAbsolutePath().toString(),
                    "metaJson", files.demMetaJson().toAbsolutePath().toString()
            );
        } catch (Exception e) {
            throw new IllegalStateException("Step1 failed: " + e.getMessage(), e);
        }
    }

    public Map<String, Object> step2GenerateWaterMask() {
        return step2GenerateWaterMask(null);
    }

    public Map<String, Object> step2GenerateWaterMask(double[] bbox4326OrNull) {
        try {
            var scenario = scenarioFactory.create(properties, bbox4326OrNull);
            GridSpec grid = scenario.grid();
            SanchalakeFiles files = scenario.files();
            Files.createDirectories(files.processedDir());

            if (Files.exists(files.maskPng())) {
                Path osmPath = Path.of(properties.getOsmPath());
                return Map.of(
                        "scenarioId", scenario.scenarioId(),
                        "bbox4326", scenario.bbox4326(),
                        "maskPng", files.maskPng().toAbsolutePath().toString(),
                        "relationId", properties.getOsmRelationId(),
                        "osmPath", osmPath.toAbsolutePath().toString()
                );
            }

            Path osmPath = Path.of(properties.getOsmPath());
            Geometry lake4326 = new OsmMultipolygonLoader().loadRelationAsGeometry(osmPath, properties.getOsmRelationId());

            CoordinateReferenceSystem src = CRS.decode("EPSG:4326", true);
            CoordinateReferenceSystem dst = CRS.decode(properties.getTargetCrs(), true);
            MathTransform toDst = CRS.findMathTransform(src, dst, true);
            Geometry lake = org.geotools.geometry.jts.JTS.transform(lake4326, toDst);

            PreparedGeometry prep = PreparedGeometryFactory.prepare(lake);
            GeometryFactory gf = new GeometryFactory(new PrecisionModel(), 0);

            int w = grid.getWidth();
            int h = grid.getHeight();
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);

            for (int y = 0; y < h; y++) {
                double cy = grid.getMaxY() - (y + 0.5) * grid.getCellSize();
                for (int x = 0; x < w; x++) {
                    double cx = grid.getMinX() + (x + 0.5) * grid.getCellSize();
                    Point p = gf.createPoint(new org.locationtech.jts.geom.Coordinate(cx, cy));
                    boolean inside = prep.contains(p);
                    int a = inside ? 255 : 0;
                    int argb = (a << 24) | 0x00FFFFFF;
                    img.setRGB(x, y, argb);
                }
            }

            ImageIO.write(img, "png", files.maskPng().toFile());
            return Map.of(
                    "scenarioId", scenario.scenarioId(),
                    "bbox4326", scenario.bbox4326(),
                    "maskPng", files.maskPng().toAbsolutePath().toString(),
                    "relationId", properties.getOsmRelationId(),
                    "osmPath", osmPath.toAbsolutePath().toString()
            );
        } catch (Exception e) {
            throw new IllegalStateException("Step2 failed: " + e.getMessage(), e);
        }
    }

    private Path downloadCopernicusDem(Path rawDir, double[] bbox4326) {
        try {
            StacSearchRequest req = new StacSearchRequest();
            req.setCollections(List.of(properties.getDemStacCollection()));
            req.setBbox(bbox4326);
            req.setLimit(10);

            log.info("[sanchalake] dem search baseUrl={} collection={} bbox=[{},{},{},{}]",
                    properties.getDemStacBaseUrl(),
                    properties.getDemStacCollection(),
                    bbox4326[0],
                    bbox4326[1],
                    bbox4326[2],
                    bbox4326[3]
            );

            List<StacItem> items = stacClient.search(properties.getDemStacBaseUrl(), req).getFeatures();
            if (items == null || items.isEmpty()) {
                throw new IllegalStateException("No STAC items found for collection=" + properties.getDemStacCollection()
                        + ", baseUrl=" + properties.getDemStacBaseUrl());
            }

            StacItem best = items.stream()
                    .filter(Objects::nonNull)
                    .max(Comparator.comparing(it -> it.getProperties() == null ? "" : it.getProperties().path("datetime").asText("")))
                    .orElse(items.get(0));

            URI href = pickAssetHref(best);
            log.info("[sanchalake] dem picked itemId={} href={}", best.getId(), href);
            String fileName = "dem_" + properties.getDemStacCollection() + ".tif";
            return stacClient.download(href, rawDir.resolve(fileName));
        } catch (Exception e) {
            throw new IllegalStateException("Download Copernicus DEM failed: " + e.getMessage(), e);
        }
    }

    private static URI pickAssetHref(StacItem item) {
        if (item.getAssets() == null || item.getAssets().isEmpty()) {
            throw new IllegalStateException("STAC item has no assets: " + item.getId());
        }
        String href = null;
        if (item.getAssets().containsKey("data")) {
            href = item.getAssets().get("data").getHref();
        }
        if (href == null) {
            href = item.getAssets().values().stream()
                    .map(a -> a == null ? null : a.getHref())
                    .filter(s -> s != null && !s.isBlank())
                    .findFirst()
                    .orElse(null);
        }
        if (href == null) {
            throw new IllegalStateException("STAC item assets missing href: " + item.getId());
        }
        return normalizeAssetUri(URI.create(href));
    }

    private static URI normalizeAssetUri(URI uri) {
        if (uri == null) return null;
        if ("s3".equalsIgnoreCase(uri.getScheme())) {
            String bucket = uri.getHost();
            String key = uri.getPath();
            if (bucket == null || bucket.isBlank() || key == null || key.isBlank()) {
                throw new IllegalStateException("Unsupported s3 uri: " + uri);
            }
            if (key.startsWith("/")) key = key.substring(1);
            return URI.create("https://" + bucket + ".s3.amazonaws.com/" + key);
        }
        return uri;
    }

    private float[] sampleDemToGrid(Path geoTiffPath, GridSpec grid) {
        GeoTiffReader reader = null;
        try {
            reader = new GeoTiffReader(geoTiffPath.toFile());
            GridCoverage2D cov = reader.read(null);
            GridGeometry2D srcGridGeometry = cov.getGridGeometry();
            Raster raster = cov.getRenderedImage().getData();

            CoordinateReferenceSystem srcCrs = cov.getCoordinateReferenceSystem2D();
            CoordinateReferenceSystem dstCrs = CRS.decode(grid.getCrs(), true);
            MathTransform toSrc = CRS.findMathTransform(dstCrs, srcCrs, true);

            int w = grid.getWidth();
            int h = grid.getHeight();
            float[] out = new float[w * h];

            double[] sample = new double[1];
            for (int y = 0; y < h; y++) {
                double py = grid.getMaxY() - (y + 0.5) * grid.getCellSize();
                for (int x = 0; x < w; x++) {
                    double px = grid.getMinX() + (x + 0.5) * grid.getCellSize();

                    double[] srcXY = transform(toSrc, px, py);
                    GridCoordinates2D gc = srcGridGeometry.worldToGrid(new DirectPosition2D(srcCrs, srcXY[0], srcXY[1]));
                    if (gc.x < raster.getMinX() || gc.y < raster.getMinY()
                            || gc.x >= raster.getMinX() + raster.getWidth()
                            || gc.y >= raster.getMinY() + raster.getHeight()) {
                        out[y * w + x] = Float.NaN;
                        continue;
                    }
                    double v = raster.getSampleDouble(gc.x, gc.y, 0);
                    out[y * w + x] = Double.isFinite(v) ? (float) v : Float.NaN;
                }
            }
            float[] minMax = minMaxFinite(out);
            log.info("[sanchalake] dem sampled path={} width={} height={} min={} max={}",
                    geoTiffPath.toAbsolutePath(), w, h, minMax[0], minMax[1]);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Sample DEM failed: " + e.getMessage(), e);
        } finally {
            if (reader != null) {
                try {
                    reader.dispose();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static double[] transform(MathTransform transform, double x, double y) {
        try {
            double[] src = new double[]{x, y};
            double[] dst = new double[2];
            transform.transform(src, 0, dst, 0, 1);
            return dst;
        } catch (Exception e) {
            throw new IllegalStateException("Transform failed: " + e.getMessage(), e);
        }
    }

    private static float[] minMaxFinite(float[] arr) {
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        for (float v : arr) {
            if (!Float.isFinite(v)) continue;
            if (v < min) min = v;
            if (v > max) max = v;
        }
        if (!Float.isFinite(min) || !Float.isFinite(max) || min == max) {
            min = 0f;
            max = 1f;
        }
        return new float[]{min, max};
    }

    private static boolean isSuspiciousDemMeta(Map<String, Object> meta) {
        if (meta == null) return true;
        double min = toDouble(meta.get("elevationMin"));
        double max = toDouble(meta.get("elevationMax"));
        return !Double.isFinite(min) || !Double.isFinite(max) || max <= min || (Math.abs(min) < 1e-6 && Math.abs(max - 1.0) < 1e-6);
    }

    private static double toDouble(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s) {
            try {
                return Double.parseDouble(s);
            } catch (NumberFormatException ignored) {
                return Double.NaN;
            }
        }
        return Double.NaN;
    }

    private static void writeF32LittleEndian(Path file, float[] data) {
        try {
            Files.createDirectories(file.getParent());
            ByteBuffer buf = ByteBuffer.allocate(data.length * 4).order(ByteOrder.LITTLE_ENDIAN);
            for (float v : data) {
                buf.putFloat(v);
            }
            Files.write(file, buf.array());
        } catch (Exception e) {
            throw new IllegalStateException("Write f32 failed: " + e.getMessage(), e);
        }
    }
}

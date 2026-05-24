package com.example.gisgallery.dem.sanchalake.application.service;

import com.example.gisgallery.common.util.TileUtils;
import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeScenario;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

/**
 * @author clpz299
 */
@Service
public class SanchalakeImageryService {

    private final SanchalakeProperties properties;
    private final SanchalakeScenarioFactory scenarioFactory;
    private final ObjectMapper objectMapper;

    public SanchalakeImageryService(SanchalakeProperties properties, SanchalakeScenarioFactory scenarioFactory, ObjectMapper objectMapper) {
        this.properties = properties;
        this.scenarioFactory = scenarioFactory;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> prepareImagery(double[] bbox4326OrNull, Integer zoomOrNull, String urlOrNull, String formatOrNull) {
        try {
            SanchalakeScenario scenario = scenarioFactory.create(properties, bbox4326OrNull);
            int zoom = zoomOrNull == null ? properties.getImageryZoom() : zoomOrNull;
            String url = (urlOrNull == null || urlOrNull.isBlank()) ? properties.getImageryTileUrl() : urlOrNull;
            String fmt = (formatOrNull == null || formatOrNull.isBlank()) ? properties.getImageryFormat() : formatOrNull;

            Files.createDirectories(scenario.files().processedDir());

            Path outFile = switch (fmt.toLowerCase()) {
                case "tif", "tiff" -> scenario.files().imageryTif(zoom);
                case "jpg", "jpeg" -> scenario.files().imageryJpg(zoom);
                default -> scenario.files().imageryPng(zoom);
            };
            Path metaFile = scenario.files().imageryMetaJson(zoom);

            if (Files.exists(outFile) && Files.exists(metaFile)) {
                @SuppressWarnings("unchecked")
                Map<String, Object> meta = objectMapper.readValue(metaFile.toFile(), Map.class);
                return Map.of(
                        "scenarioId", scenario.scenarioId(),
                        "zoom", zoom,
                        "format", fmt,
                        "file", outFile.toAbsolutePath().toString(),
                        "meta", meta
                );
            }

            TileUtils.TileMatrixSet matrixSet = TileUtils.detectMatrixSetPublic(url);
            String extent = String.format(java.util.Locale.ROOT, "%f,%f,%f,%f", scenario.bbox4326()[0], scenario.bbox4326()[1], scenario.bbox4326()[2], scenario.bbox4326()[3]);

            TileUtils.TileImage tileImage = TileUtils.mergeToTileImage(TileUtils.httpTileSource(url), extent, zoom, matrixSet, 16);
            TileUtils.OutputFormat outputFormat = switch (fmt.toLowerCase()) {
                case "tif", "tiff" -> TileUtils.OutputFormat.TIF;
                case "jpg", "jpeg" -> TileUtils.OutputFormat.JPG;
                default -> TileUtils.OutputFormat.PNG;
            };

            try (OutputStream out = Files.newOutputStream(outFile)) {
                outputFormat.writer().write(tileImage, out);
            }

            Map<String, Object> meta = Map.ofEntries(
                    Map.entry("generatedAt", Instant.now().toString()),
                    Map.entry("bboxRequested", scenario.bbox4326()),
                    Map.entry("bboxActual", tileImage.bbox().toCsv()),
                    Map.entry("zoom", zoom),
                    Map.entry("matrixSet", tileImage.matrixSet().name()),
                    Map.entry("tileRange", Map.of(
                            "minX", tileImage.tileRange().minX(),
                            "minY", tileImage.tileRange().minY(),
                            "maxX", tileImage.tileRange().maxX(),
                            "maxY", tileImage.tileRange().maxY(),
                            "z", tileImage.tileRange().zoom()
                    )),
                    Map.entry("pixelWidth", tileImage.image().getWidth()),
                    Map.entry("pixelHeight", tileImage.image().getHeight()),
                    Map.entry("tileUrlTemplate", url),
                    Map.entry("format", fmt)
            );
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(metaFile.toFile(), meta);

            return Map.of(
                    "scenarioId", scenario.scenarioId(),
                    "zoom", zoom,
                    "format", fmt,
                    "file", outFile.toAbsolutePath().toString(),
                    "meta", meta
            );
        } catch (Exception e) {
            throw new IllegalStateException("Prepare imagery failed: " + e.getMessage(), e);
        }
    }
}


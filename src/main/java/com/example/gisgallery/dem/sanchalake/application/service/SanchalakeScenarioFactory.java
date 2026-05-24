package com.example.gisgallery.dem.sanchalake.application.service;

import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.GridSpec;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeFiles;
import com.example.gisgallery.dem.sanchalake.domain.SanchalakeScenario;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.Locale;

/**
 * @author clpz299
 */
@Service
public class SanchalakeScenarioFactory {

    private final GridSpecFactory gridSpecFactory;

    public SanchalakeScenarioFactory(GridSpecFactory gridSpecFactory) {
        this.gridSpecFactory = gridSpecFactory;
    }

    public SanchalakeScenario create(SanchalakeProperties properties, double[] bbox4326OrNull) {
        double[] bbox = normalizeBbox(properties, bbox4326OrNull);
        GridSpec grid = gridSpecFactory.create(properties, bbox);
        String scenarioId = scenarioId(bbox);
        Path root = Path.of(properties.getWorkDir()).resolve("scenarios").resolve(scenarioId);
        SanchalakeFiles files = new SanchalakeFiles(root);
        return new SanchalakeScenario(scenarioId, bbox, grid, root, files);
    }

    private static double[] normalizeBbox(SanchalakeProperties properties, double[] bbox4326OrNull) {
        if (bbox4326OrNull == null) {
            return new double[]{properties.getMinLon(), properties.getMinLat(), properties.getMaxLon(), properties.getMaxLat()};
        }
        if (bbox4326OrNull.length != 4) {
            throw new IllegalArgumentException("bbox must be [minLon,minLat,maxLon,maxLat]");
        }
        return bbox4326OrNull;
    }

    private static String scenarioId(double[] bbox) {
        return "bbox_" + fmt(bbox[0]) + "_" + fmt(bbox[1]) + "_" + fmt(bbox[2]) + "_" + fmt(bbox[3]);
    }

    private static String fmt(double v) {
        String s = String.format(Locale.ROOT, "%.5f", v);
        s = s.replace("-", "m");
        s = s.replace(".", "p");
        return s;
    }
}


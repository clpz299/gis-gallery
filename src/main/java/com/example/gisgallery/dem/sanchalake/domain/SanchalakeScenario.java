package com.example.gisgallery.dem.sanchalake.domain;

import java.nio.file.Path;

/**
 * @author clpz299
 */
public record SanchalakeScenario(
        String scenarioId,
        double[] bbox4326,
        GridSpec grid,
        Path root,
        SanchalakeFiles files
) {
}


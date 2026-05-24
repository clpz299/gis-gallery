package com.example.gisgallery.dem.sanchalake.domain;

import lombok.Value;

/**
 * @author clpz299
 */
@Value
public class GridSpec {
    String crs;
    double minX;
    double minY;
    double maxX;
    double maxY;
    double cellSize;
    int width;
    int height;
}

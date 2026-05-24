package com.example.gisgallery.dem.sanchalake.application.service;

import com.example.gisgallery.dem.sanchalake.config.SanchalakeProperties;
import com.example.gisgallery.dem.sanchalake.domain.GridSpec;
import org.geotools.referencing.CRS;
import org.opengis.referencing.crs.CoordinateReferenceSystem;
import org.opengis.referencing.operation.MathTransform;
import org.springframework.stereotype.Service;

/**
 * @author clpz299
 */
@Service
public class GridSpecFactory {

    public GridSpec create(SanchalakeProperties properties) {
        return create(properties, null);
    }

    public GridSpec create(SanchalakeProperties properties, double[] bbox4326OrNull) {
        try {
            CoordinateReferenceSystem src = CRS.decode("EPSG:4326", true);
            CoordinateReferenceSystem dst = CRS.decode(properties.getTargetCrs(), true);
            MathTransform toDst = CRS.findMathTransform(src, dst, true);

            double minLon = properties.getMinLon();
            double minLat = properties.getMinLat();
            double maxLon = properties.getMaxLon();
            double maxLat = properties.getMaxLat();
            if (bbox4326OrNull != null) {
                if (bbox4326OrNull.length != 4) {
                    throw new IllegalArgumentException("bbox must be [minLon,minLat,maxLon,maxLat]");
                }
                minLon = bbox4326OrNull[0];
                minLat = bbox4326OrNull[1];
                maxLon = bbox4326OrNull[2];
                maxLat = bbox4326OrNull[3];
            }

            double[] p1 = transform(toDst, minLon, minLat);
            double[] p2 = transform(toDst, maxLon, maxLat);

            double minX = Math.min(p1[0], p2[0]);
            double minY = Math.min(p1[1], p2[1]);
            double maxX = Math.max(p1[0], p2[0]);
            double maxY = Math.max(p1[1], p2[1]);

            double cell = properties.getResolutionMeters();
            if (!(cell > 0)) {
                throw new IllegalArgumentException("resolutionMeters must be > 0");
            }

            double snappedMinX = Math.floor(minX / cell) * cell;
            double snappedMinY = Math.floor(minY / cell) * cell;
            double snappedMaxX = Math.ceil(maxX / cell) * cell;
            double snappedMaxY = Math.ceil(maxY / cell) * cell;

            int width = Math.max(1, (int) Math.round((snappedMaxX - snappedMinX) / cell));
            int height = Math.max(1, (int) Math.round((snappedMaxY - snappedMinY) / cell));

            return new GridSpec(properties.getTargetCrs(), snappedMinX, snappedMinY, snappedMaxX, snappedMaxY, cell, width, height);
        } catch (Exception e) {
            throw new IllegalStateException("Create GridSpec failed: " + e.getMessage(), e);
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
}

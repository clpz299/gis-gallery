package com.example.gisgallery.dem.sanchalake.domain;

import java.nio.file.Path;

/**
 * @author clpz299
 */
public class SanchalakeFiles {

    private final Path root;

    public SanchalakeFiles(Path root) {
        this.root = root;
    }

    public Path root() {
        return root;
    }

    public Path rawDir() {
        return root.resolve("raw");
    }

    public Path processedDir() {
        return root.resolve("processed");
    }

    public Path heightmapPng() {
        return processedDir().resolve("heightmap_rg.png");
    }

    public Path demF32() {
        return processedDir().resolve("dem_f32_le.bin");
    }

    public Path demMetaJson() {
        return processedDir().resolve("dem_meta.json");
    }

    public Path maskPng() {
        return processedDir().resolve("water_mask.png");
    }

    public Path flowDirU8() {
        return processedDir().resolve("flow_dir_u8.bin");
    }

    public Path flowmapPng() {
        return processedDir().resolve("flow_rg.png");
    }

    public Path flowmapDinfPng() {
        return processedDir().resolve("flow_dinf_rg.png");
    }

    public Path flowmapEnhancedPng() {
        return processedDir().resolve("flow_rg_enhanced.png");
    }

    public Path imageryPng(int zoom) {
        return processedDir().resolve("imagery_z" + zoom + ".png");
    }

    public Path imageryJpg(int zoom) {
        return processedDir().resolve("imagery_z" + zoom + ".jpg");
    }

    public Path imageryTif(int zoom) {
        return processedDir().resolve("imagery_z" + zoom + ".tif");
    }

    public Path imageryMetaJson(int zoom) {
        return processedDir().resolve("imagery_z" + zoom + "_meta.json");
    }
}

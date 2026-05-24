package com.example.gisgallery.dem.sanchalake.api.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * @author clpz299
 */
@Data
public class SanchalakeStepRequest {
    private double[] bbox;

    private String localGeoTiffPath;

    private String flowModel;

    private List<Map<String, Object>> inlets;
    private List<Map<String, Object>> outlets;
    private Double sigmaMeters;
    private Double weight;
    private Double blend;

    private Boolean useEnhancedFlow;
    private Integer steps;
    private Double dtSeconds;
    private Double diffusion;
    private Double decay;
    private Integer frameStride;
    private List<Map<String, Object>> sources;

    private Integer imageryZoom;
    private String imageryUrl;
    private String imageryFormat;
}

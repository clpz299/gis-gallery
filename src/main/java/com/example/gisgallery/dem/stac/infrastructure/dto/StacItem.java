package com.example.gisgallery.dem.stac.infrastructure.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * @author clpz299
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class StacItem {
    private String type;
    private String id;
    private List<Double> bbox;
    private JsonNode properties;
    private Map<String, StacAsset> assets;
}

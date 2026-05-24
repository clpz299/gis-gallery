package com.example.gisgallery.dem.stac.infrastructure.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

/**
 * @author clpz299
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class StacAsset {
    private String href;
    private String type;
    private String title;
    private List<String> roles;
}

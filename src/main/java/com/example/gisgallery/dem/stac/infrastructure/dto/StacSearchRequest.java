package com.example.gisgallery.dem.stac.infrastructure.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;

/**
 * @author clpz299
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class StacSearchRequest {
    private List<String> collections;

    private double[] bbox;

    private String datetime;

    private int limit = 10;
}

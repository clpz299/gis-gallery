package com.example.gisgallery.dem.stac.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @author clpz299
 */
@Data
@ConfigurationProperties(prefix = "dem.stac")
public class StacProperties {
    private String baseUrl = "https://stac.dataspace.copernicus.eu/v1";
    private String authorization;
    private Duration connectTimeout = Duration.ofSeconds(20);
    private Duration requestTimeout = Duration.ofMinutes(2);
}

package com.example.gisgallery.dem.stac.cdse.config;

import com.example.gisgallery.dem.stac.cdse.infrastructure.CdseTokenService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * @author clpz299
 */
@Configuration
@EnableConfigurationProperties(CdseAuthProperties.class)
public class CdseAuthConfig {

    @Bean
    public CdseTokenService cdseTokenService(ObjectMapper objectMapper, CdseAuthProperties properties) {
        return new CdseTokenService(objectMapper, properties);
    }
}


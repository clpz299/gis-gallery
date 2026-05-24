package com.example.gisgallery.dem.stac.config;

import com.example.gisgallery.dem.stac.infrastructure.StacClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * @author clpz299
 */
@Configuration
@EnableConfigurationProperties(StacProperties.class)
public class StacConfig {

    @Bean
    public StacClient stacClient(ObjectMapper objectMapper, StacProperties properties, ObjectProvider<StacClient.AuthorizationProvider> authorizationProvider) {
        return new StacClient(objectMapper, properties, authorizationProvider.getIfAvailable());
    }
}

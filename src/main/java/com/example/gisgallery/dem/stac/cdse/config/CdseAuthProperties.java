package com.example.gisgallery.dem.stac.cdse.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * @author clpz299
 */
@Data
@ConfigurationProperties(prefix = "cdse.auth")
public class CdseAuthProperties {
    private String tokenUrl = "https://identity.dataspace.copernicus.eu/auth/realms/CDSE/protocol/openid-connect/token";
    private String clientId = "cdse-public";
    private String username;
    private String password;
    private String passwordEnc;
    private String cryptoKeyBase64;
    private Duration connectTimeout = Duration.ofSeconds(20);
    private Duration requestTimeout = Duration.ofSeconds(20);
    private Duration refreshSkew = Duration.ofSeconds(60);
}


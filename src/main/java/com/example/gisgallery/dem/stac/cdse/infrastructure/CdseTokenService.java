package com.example.gisgallery.dem.stac.cdse.infrastructure;

import com.example.gisgallery.dem.stac.cdse.config.CdseAuthProperties;
import com.example.gisgallery.dem.stac.cdse.infrastructure.dto.CdseTokenResponse;
import com.example.gisgallery.dem.stac.infrastructure.StacClient;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * @author clpz299
 */
public class CdseTokenService implements StacClient.AuthorizationProvider {

    private final ObjectMapper objectMapper;
    private final CdseAuthProperties properties;
    private final HttpClient httpClient;

    private volatile String cachedAuthHeader;
    private volatile Instant expiresAt;
    private volatile String runtimeUsername;
    private volatile String runtimePassword;

    public CdseTokenService(ObjectMapper objectMapper, CdseAuthProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Optional.ofNullable(properties.getConnectTimeout()).orElse(Duration.ofSeconds(20)))
                .build();
    }

    @Override
    public String getAuthorization() {
        if (!hasCredentials()) {
            return null;
        }
        String v = cachedAuthHeader;
        Instant exp = expiresAt;
        if (v != null && exp != null && exp.isAfter(Instant.now())) {
            return v;
        }
        synchronized (this) {
            v = cachedAuthHeader;
            exp = expiresAt;
            if (v != null && exp != null && exp.isAfter(Instant.now())) {
                return v;
            }
            refreshToken();
            return cachedAuthHeader;
        }
    }

    public void login(String username, String password) {
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("username is required");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalArgumentException("password is required");
        }
        synchronized (this) {
            runtimeUsername = username;
            runtimePassword = password;
            cachedAuthHeader = null;
            expiresAt = null;
        }
        getAuthorization();
    }

    public void logout() {
        synchronized (this) {
            runtimeUsername = null;
            runtimePassword = null;
            cachedAuthHeader = null;
            expiresAt = null;
        }
    }

    public boolean isLoggedIn() {
        return cachedAuthHeader != null && expiresAt != null && expiresAt.isAfter(Instant.now());
    }

    private void refreshToken() {
        try {
            String username = runtimeUsername;
            String password = runtimePassword;
            if (username == null || username.isBlank() || password == null || password.isBlank()) {
                username = properties.getUsername();
                String pwdCandidate = properties.getPasswordEnc();
                if (pwdCandidate == null || pwdCandidate.isBlank()) {
                    pwdCandidate = properties.getPassword();
                }
                password = SecretCrypto.decryptIfNeeded(pwdCandidate, properties.getCryptoKeyBase64());
            }
            if (username == null || username.isBlank()) {
                throw new IllegalStateException("cdse auth username is required");
            }
            if (password == null || password.isBlank()) {
                throw new IllegalStateException("cdse auth password is required");
            }

            String body = form(
                    "grant_type", "password",
                    "client_id", properties.getClientId() == null ? "cdse-public" : properties.getClientId(),
                    "username", username,
                    "password", password
            );

            URI uri = URI.create(properties.getTokenUrl());
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Optional.ofNullable(properties.getRequestTimeout()).orElse(Duration.ofSeconds(20)))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();

            HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                throw new IllegalStateException("CDSE token request failed, status=" + resp.statusCode());
            }

            CdseTokenResponse tr = objectMapper.readValue(resp.body(), CdseTokenResponse.class);
            if (tr.getAccessToken() == null || tr.getAccessToken().isBlank()) {
                throw new IllegalStateException("CDSE token response missing access_token");
            }

            String tokenType = tr.getTokenType();
            if (tokenType == null || tokenType.isBlank()) tokenType = "Bearer";

            cachedAuthHeader = tokenType + " " + tr.getAccessToken();

            long expiresIn = tr.getExpiresIn();
            if (expiresIn <= 0) expiresIn = 60;
            Duration skew = Optional.ofNullable(properties.getRefreshSkew()).orElse(Duration.ofSeconds(60));
            Instant exp = Instant.now().plusSeconds(expiresIn).minus(skew);
            if (!exp.isAfter(Instant.now())) {
                exp = Instant.now().plusSeconds(1);
            }
            expiresAt = exp;
        } catch (Exception e) {
            cachedAuthHeader = null;
            expiresAt = null;
            throw new IllegalStateException("CDSE token refresh failed: " + e.getMessage(), e);
        }
    }

    private static String form(String... kv) {
        if (kv.length % 2 != 0) {
            throw new IllegalArgumentException("kv must be even");
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < kv.length; i += 2) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(kv[i], StandardCharsets.UTF_8));
            sb.append('=');
            sb.append(URLEncoder.encode(kv[i + 1], StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private boolean hasCredentials() {
        if (runtimeUsername != null && !runtimeUsername.isBlank() && runtimePassword != null && !runtimePassword.isBlank()) {
            return true;
        }
        String u = properties.getUsername();
        String p = properties.getPasswordEnc();
        if (p == null || p.isBlank()) p = properties.getPassword();
        return u != null && !u.isBlank() && p != null && !p.isBlank();
    }
}

package com.example.gisgallery.dem.stac.infrastructure;

import com.example.gisgallery.dem.stac.config.StacProperties;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacItemCollection;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacSearchRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Optional;

/**
 * @author clpz299
 */
public class StacClient {

    private static final Logger log = LoggerFactory.getLogger(StacClient.class);

    private final ObjectMapper objectMapper;
    private final StacProperties properties;
    private final HttpClient httpClient;
    private final AuthorizationProvider authorizationProvider;

    public StacClient(ObjectMapper objectMapper, StacProperties properties, AuthorizationProvider authorizationProvider) {
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.authorizationProvider = authorizationProvider;
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Optional.ofNullable(properties.getConnectTimeout()).orElse(Duration.ofSeconds(20)))
                .build();
    }

    public StacItemCollection search(StacSearchRequest request) {
        return search(properties.getBaseUrl(), request, true);
    }

    public StacItemCollection search(String baseUrl, StacSearchRequest request) {
        return search(baseUrl, request, shouldAttachAuth(baseUrl));
    }

    public StacItemCollection search(String baseUrl, StacSearchRequest request, boolean attachAuth) {
        try {
            validateSearchRequest(request);
            URI uri = URI.create(normalizeBaseUrl(baseUrl) + "/search");
            byte[] payload = objectMapper.writeValueAsBytes(request);

            log.info("[stac] search url={} collections={} bbox={} datetime={} limit={} attachAuth={}",
                    uri,
                    request.getCollections(),
                    request.getBbox() == null ? null : java.util.Arrays.toString(request.getBbox()),
                    request.getDatetime(),
                    request.getLimit(),
                    attachAuth
            );

            HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                    .timeout(Optional.ofNullable(properties.getRequestTimeout()).orElse(Duration.ofMinutes(2)))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(payload));

            if (attachAuth) {
                String auth = resolveAuthorization();
                if (auth != null) {
                    builder.header("Authorization", auth);
                }
            }

            HttpResponse<byte[]> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                log.warn("[stac] search failed status={} url={}", resp.statusCode(), uri);
                throw new IllegalStateException("STAC search failed, status=" + resp.statusCode());
            }
            return objectMapper.readValue(resp.body(), StacItemCollection.class);
        } catch (Exception e) {
            throw new IllegalStateException("STAC search failed: " + e.getMessage(), e);
        }
    }

    public Path download(URI href, Path destFile) {
        return download(href, destFile, shouldAttachAuth(href == null ? null : href.toString()));
    }

    public Path download(URI href, Path destFile, boolean attachAuth) {
        try {
            if (href == null) {
                throw new IllegalArgumentException("href is required");
            }
            if (destFile == null) {
                throw new IllegalArgumentException("destFile is required");
            }
            Files.createDirectories(destFile.getParent());

            log.info("[stac] download url={} dest={} attachAuth={}", href, destFile.toAbsolutePath(), attachAuth);

            HttpRequest.Builder builder = HttpRequest.newBuilder(href)
                    .timeout(Optional.ofNullable(properties.getRequestTimeout()).orElse(Duration.ofMinutes(2)))
                    .GET();

            if (attachAuth) {
                String auth = resolveAuthorization();
                if (auth != null) {
                    builder.header("Authorization", auth);
                }
            }

            HttpResponse<InputStream> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                byte[] err = null;
                try (InputStream in = resp.body()) {
                    err = in.readNBytes(1024);
                } catch (Exception ignored) {
                }
                String errText = err == null ? "" : new String(err, java.nio.charset.StandardCharsets.UTF_8);
                log.warn("[stac] download failed status={} url={} body={}", resp.statusCode(), href, errText);
                throw new IllegalStateException("STAC asset download failed, status=" + resp.statusCode());
            }

            try (InputStream in = resp.body()) {
                Files.copy(in, destFile, StandardCopyOption.REPLACE_EXISTING);
            }
            return destFile;
        } catch (Exception e) {
            throw new IllegalStateException("STAC asset download failed: " + e.getMessage(), e);
        }
    }

    private static String normalizeBaseUrl(String baseUrl) {
        String s = baseUrl == null ? "" : baseUrl.trim();
        if (s.endsWith("/")) return s.substring(0, s.length() - 1);
        return s;
    }

    private void validateSearchRequest(StacSearchRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        if (request.getLimit() <= 0 || request.getLimit() > 1000) {
            throw new IllegalArgumentException("limit must be in [1,1000]");
        }
        double[] bbox = request.getBbox();
        if (bbox != null && bbox.length != 4) {
            throw new IllegalArgumentException("bbox must be [minLon,minLat,maxLon,maxLat]");
        }
    }

    private String resolveAuthorization() {
        String auth = properties.getAuthorization();
        if (auth != null && !auth.isBlank()) {
            return auth;
        }
        if (authorizationProvider == null) {
            return null;
        }
        String v = authorizationProvider.getAuthorization();
        if (v == null || v.isBlank()) return null;
        return v;
    }

    private boolean shouldAttachAuth(String baseUrl) {
        if (baseUrl == null) return false;
        String s = baseUrl.toLowerCase();
        return s.contains("dataspace.copernicus.eu");
    }

    public interface AuthorizationProvider {
        String getAuthorization();
    }
}

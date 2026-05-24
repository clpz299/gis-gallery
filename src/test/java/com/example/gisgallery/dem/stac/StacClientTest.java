package com.example.gisgallery.dem.stac;

import com.example.gisgallery.dem.stac.config.StacProperties;
import com.example.gisgallery.dem.stac.infrastructure.StacClient;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacItemCollection;
import com.example.gisgallery.dem.stac.infrastructure.dto.StacSearchRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

class StacClientTest {

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        baseUrl = "http://127.0.0.1:" + port + "/stac";

        server.createContext("/stac/search", this::handleSearch);
        server.createContext("/asset/mock.tif", this::handleAsset);
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void search_and_download_work() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        StacProperties props = new StacProperties();
        props.setBaseUrl(baseUrl);
        props.setConnectTimeout(Duration.ofSeconds(2));
        props.setRequestTimeout(Duration.ofSeconds(2));

        StacClient client = new StacClient(mapper, props, null);

        StacSearchRequest req = new StacSearchRequest();
        req.setCollections(List.of("cop-dem-glo-30"));
        req.setBbox(new double[]{104.25, 30.38, 104.48, 30.58});
        req.setLimit(1);

        StacItemCollection resp = client.search(req);
        Assertions.assertNotNull(resp);
        Assertions.assertEquals("FeatureCollection", resp.getType());
        Assertions.assertNotNull(resp.getFeatures());
        Assertions.assertEquals(1, resp.getFeatures().size());
        Assertions.assertEquals("mock-item", resp.getFeatures().get(0).getId());
        Assertions.assertTrue(resp.getFeatures().get(0).getAssets().containsKey("data"));

        Path tmp = Files.createTempFile("stac_", ".tif");
        try {
            client.download(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/asset/mock.tif"), tmp);
            byte[] bytes = Files.readAllBytes(tmp);
            Assertions.assertEquals("MOCK_TIFF", new String(bytes, StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private void handleSearch(HttpExchange ex) {
        try {
            byte[] body = ex.getRequestBody().readAllBytes();
            Assertions.assertTrue(body.length > 0);
            var n = new ObjectMapper().readTree(body);
            Assertions.assertTrue(n.has("collections"));
            Assertions.assertTrue(n.get("collections").isArray());
            Assertions.assertTrue(n.has("bbox"));
            Assertions.assertTrue(n.get("bbox").isArray());
            Assertions.assertEquals(4, n.get("bbox").size());
            Assertions.assertTrue(n.has("limit"));

            String json = """
                    {
                      "type": "FeatureCollection",
                      "features": [
                        {
                          "type": "Feature",
                          "id": "mock-item",
                          "bbox": [104.25, 30.38, 104.48, 30.58],
                          "properties": { "datetime": "2026-01-01T00:00:00Z" },
                          "assets": {
                            "data": {
                              "href": "http://127.0.0.1:%d/asset/mock.tif",
                              "type": "image/tiff"
                            }
                          }
                        }
                      ]
                    }
                    """.formatted(server.getAddress().getPort());

            byte[] resp = json.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, resp.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(resp);
            }
        } catch (Exception e) {
            try {
                ex.sendResponseHeaders(500, 0);
            } catch (Exception ignored) {
            }
        } finally {
            ex.close();
        }
    }

    private void handleAsset(HttpExchange ex) {
        try {
            byte[] resp = "MOCK_TIFF".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/octet-stream");
            ex.sendResponseHeaders(200, resp.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(resp);
            }
        } catch (Exception e) {
            try {
                ex.sendResponseHeaders(500, 0);
            } catch (Exception ignored) {
            }
        } finally {
            ex.close();
        }
    }
}

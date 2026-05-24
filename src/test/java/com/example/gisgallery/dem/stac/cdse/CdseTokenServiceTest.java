package com.example.gisgallery.dem.stac.cdse;

import com.example.gisgallery.dem.stac.cdse.config.CdseAuthProperties;
import com.example.gisgallery.dem.stac.cdse.infrastructure.CdseTokenService;
import com.example.gisgallery.dem.stac.cdse.infrastructure.SecretCrypto;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicInteger;

class CdseTokenServiceTest {

    private HttpServer server;
    private String tokenUrl;
    private final AtomicInteger counter = new AtomicInteger();

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        tokenUrl = "http://127.0.0.1:" + port + "/token";
        server.createContext("/token", this::handleToken);
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void token_is_requested_and_refreshed() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        CdseAuthProperties p = new CdseAuthProperties();
        p.setTokenUrl(tokenUrl);
        p.setUsername("u");
        p.setPassword("p");
        p.setRequestTimeout(Duration.ofSeconds(2));
        p.setConnectTimeout(Duration.ofSeconds(2));
        p.setRefreshSkew(Duration.ZERO);

        CdseTokenService svc = new CdseTokenService(mapper, p);
        String t1 = svc.getAuthorization();
        Assertions.assertTrue(t1.startsWith("Bearer "));
        Thread.sleep(1100);
        String t2 = svc.getAuthorization();
        Assertions.assertNotEquals(t1, t2);
    }

    @Test
    void encrypted_password_is_supported() {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) key[i] = (byte) i;
        String keyB64 = Base64.getEncoder().encodeToString(key);
        String enc = SecretCrypto.encryptToEnc("plain", keyB64);
        String dec = SecretCrypto.decryptIfNeeded(enc, keyB64);
        Assertions.assertEquals("plain", dec);
    }

    private void handleToken(HttpExchange ex) {
        try {
            String ct = ex.getRequestHeaders().getFirst("Content-Type");
            Assertions.assertTrue(ct != null && ct.startsWith("application/x-www-form-urlencoded"));

            byte[] body = ex.getRequestBody().readAllBytes();
            String s = new String(body, StandardCharsets.UTF_8);
            Assertions.assertTrue(s.contains("grant_type=password"));
            Assertions.assertTrue(s.contains("client_id=cdse-public"));
            Assertions.assertTrue(s.contains("username=u"));
            Assertions.assertTrue(s.contains("password=p"));

            int n = counter.incrementAndGet();
            String json = "{\"access_token\":\"tok" + n + "\",\"expires_in\":1,\"token_type\":\"Bearer\"}";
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
}


package com.bodeul.core.place;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KakaoLocalTransportTests {
    private HttpServer server;
    private final AtomicInteger count = new AtomicInteger();
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v2/local/search/keyword.json", exchange -> {
            try (exchange) {
                count.incrementAndGet();
                String query = exchange.getRequestURI().getQuery();
                if (query.startsWith("query=redirect&")) {
                    exchange.getResponseHeaders().set("Location", "/other");
                    exchange.sendResponseHeaders(302, -1);
                    return;
                }
                if (query.startsWith("query=slow&")) {
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                byte[] response = "{\"documents\":[]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.createContext("/other", exchange -> {
            try (exchange) {
                count.incrementAndGet();
                exchange.sendResponseHeaders(401, -1);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
    }

    @Test
    void acceptsResponsesButNeverFollowsRedirectsOrRepeatsSlowRequests() {
        KakaoLocalProperties properties = new KakaoLocalProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        properties.setRestApiKey("local-only");
        properties.setReadTimeout(Duration.ofSeconds(1));
        KakaoLocalConfiguration config = new KakaoLocalConfiguration();
        try (HttpClient transport = config.kakaoLocalHttpClient(properties)) {
            assertThat(transport.connectTimeout()).contains(properties.getConnectTimeout());
            assertThat(transport.followRedirects()).isEqualTo(HttpClient.Redirect.NEVER);
            RestClient rest = config.kakaoLocalRestClient(properties, transport);
            KakaoLocalClient client = new KakaoLocalClient(rest, properties, new ObjectMapper());
            assertThat(client.search("test", PlaceSearchCategory.PHARMACY)).isEmpty();
            for (String query : new String[]{"redirect", "slow"}) {
                assertThatThrownBy(() -> client.search(query, PlaceSearchCategory.PHARMACY))
                        .isInstanceOfSatisfying(KakaoLocalClient.KakaoLocalClientException.class,
                                ex -> assertThat(ex.failure()).isEqualTo(KakaoLocalClient.Failure.UNAVAILABLE));
            }
            assertThat(count.get()).isEqualTo(3);
        } finally {
            release.countDown();
        }
    }
}

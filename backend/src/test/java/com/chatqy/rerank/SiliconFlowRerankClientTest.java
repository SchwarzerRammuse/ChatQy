package com.chatqy.rerank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SiliconFlowRerankClientTest {

    private HttpServer server;
    private int port;
    private final AtomicReference<String> lastBody = new AtomicReference<>();
    private final AtomicReference<String> lastAuth = new AtomicReference<>();
    private volatile int responseStatus;
    private volatile String responseBody;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/rerank", exchange -> {
            lastAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        server.start();
        port = server.getAddress().getPort();
        responseStatus = 200;
        responseBody = "{\"results\":[]}";
        lastBody.set(null);
        lastAuth.set(null);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void shouldCallRerankEndpointAndSortByRelevanceDescending() throws Exception {
        responseBody = """
                {
                  "results": [
                    {"index": 2, "relevance_score": 0.2},
                    {"index": 0, "relevance_score": 0.9},
                    {"index": 1, "relevance_score": 0.6}
                  ]
                }
                """;
        SiliconFlowRerankClient client = new SiliconFlowRerankClient(properties("test-key"));

        List<RerankItem> results = client.rerank("周末去哪喝茶", List.of("切片A", "切片B", "切片C"), 2);

        assertThat(results).containsExactly(
                new RerankItem(0, 0.9),
                new RerankItem(1, 0.6));
        assertThat(lastAuth.get()).isEqualTo("Bearer test-key");
        JsonNode requestJson = JsonMapper.shared().readTree(lastBody.get());
        assertThat(requestJson.path("model").asString()).isEqualTo("BAAI/bge-reranker-v2-m3");
        assertThat(requestJson.path("query").asString()).isEqualTo("周末去哪喝茶");
        assertThat(requestJson.path("documents").size()).isEqualTo(3);
        assertThat(requestJson.path("documents").get(1).asString()).isEqualTo("切片B");
        assertThat(requestJson.path("top_n").asInt()).isEqualTo(2);
    }

    @Test
    void shouldReturnEmptyWithoutHttpCallWhenDocumentsEmpty() {
        SiliconFlowRerankClient client = new SiliconFlowRerankClient(properties("test-key"));

        assertThat(client.rerank("问题", List.of(), 5)).isEmpty();
        assertThat(lastBody.get()).isNull();
        assertThat(lastAuth.get()).isNull();
    }

    @Test
    void shouldFailWhenApiKeyMissing() {
        SiliconFlowRerankClient client = new SiliconFlowRerankClient(properties(""));

        assertThatThrownBy(() -> client.rerank("问题", List.of("切片A"), 1))
                .isInstanceOf(RerankException.class)
                .hasMessageContaining("api key");
    }

    @Test
    void shouldWrapHttpErrorInRerankException() {
        responseStatus = 500;
        responseBody = "{\"message\":\"internal error\"}";
        SiliconFlowRerankClient client = new SiliconFlowRerankClient(properties("test-key"));

        assertThatThrownBy(() -> client.rerank("问题", List.of("切片A"), 1))
                .isInstanceOf(RerankException.class)
                .hasMessageContaining("HTTP 状态码=500");
    }

    @Test
    void shouldRejectMalformedResponseOrOutOfRangeIndex() {
        responseBody = "{\"results\":[{\"index\":5,\"relevance_score\":0.9}]}";
        SiliconFlowRerankClient client = new SiliconFlowRerankClient(properties("test-key"));

        assertThatThrownBy(() -> client.rerank("问题", List.of("切片A"), 1))
                .isInstanceOf(RerankException.class)
                .hasMessageContaining("越界");

        responseBody = "{\"not_results\":[]}";
        assertThatThrownBy(() -> client.rerank("问题", List.of("切片A"), 1))
                .isInstanceOf(RerankException.class)
                .hasMessageContaining("results");
    }

    @Test
    void shouldRejectInvalidArguments() {
        SiliconFlowRerankClient client = new SiliconFlowRerankClient(properties("test-key"));

        assertThatThrownBy(() -> client.rerank("  ", List.of("切片A"), 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.rerank("问题", List.of("切片A"), 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RerankProperties("", "key", "model",
                Duration.ofSeconds(1), Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RerankProperties("http://localhost", "key", "model",
                Duration.ZERO, Duration.ofSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private RerankProperties properties(String apiKey) {
        return new RerankProperties(
                "http://127.0.0.1:" + port + "/v1",
                apiKey,
                "BAAI/bge-reranker-v2-m3",
                Duration.ofSeconds(2),
                Duration.ofSeconds(3));
    }
}
package com.chatqy.manage;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** 通过 Qdrant HTTP API 做管理操作：按 corpus_id 删除向量点、更新集合 HNSW 参数。 */
@Component
public class QdrantAdminClient {

    private final RestClient restClient;
    private final String collection;

    public QdrantAdminClient(
            @Value("${chatqy.qdrant.http-base-url:http://127.0.0.1:6333}") String baseUrl,
            @Value("${spring.ai.vectorstore.qdrant.collection-name:chatqy_chunks}") String collection) {
        this.restClient = RestClient.builder().baseUrl(baseUrl).build();
        this.collection = collection;
    }

    public void deleteCorpusPoints(long corpusId) {
        Map<String, Object> filter = Map.of(
                "must", List.of(Map.of(
                        "key", "corpus_id",
                        "match", Map.of("value", Math.toIntExact(corpusId)))));
        try {
            restClient.post()
                    .uri("/collections/{collection}/points/delete?wait=true", collection)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("filter", filter))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException ex) {
            throw new QdrantAdminException("删除 Qdrant 中 corpusId=" + corpusId + " 的向量点失败", ex);
        }
    }

    public void updateHnsw(int m, int efConstruct) {
        Map<String, Object> body = Map.of(
                "hnsw_config", Map.of("m", m, "ef_construct", efConstruct));
        try {
            restClient.patch()
                    .uri("/collections/{collection}", collection)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RuntimeException ex) {
            throw new QdrantAdminException("更新 Qdrant HNSW 配置失败", ex);
        }
    }
}
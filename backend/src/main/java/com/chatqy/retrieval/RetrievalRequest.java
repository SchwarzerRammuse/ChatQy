package com.chatqy.retrieval;

import java.util.List;
import java.util.Objects;

/** 一次全库向量召回请求，所有参数都已解析完成；语料只作为切片来源元数据，不再作为检索过滤条件。 */
public record RetrievalRequest(
        String query,
        int topK,
        double similarityThreshold,
        List<String> speakers) {

    public RetrievalRequest {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query 不能为空");
        }
        query = query.trim();
        if (topK <= 0) {
            throw new IllegalArgumentException("topK 必须大于 0");
        }
        if (Double.isNaN(similarityThreshold) || similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalArgumentException("similarityThreshold 必须在 [0, 1] 范围内");
        }
        speakers = speakers == null ? List.of() : speakers.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .toList();
    }

    public static RetrievalRequest withDefaults(String query, RetrievalOptions defaults) {
        Objects.requireNonNull(defaults, "defaults 不能为空");
        return new RetrievalRequest(
                query,
                defaults.topK(),
                defaults.similarityThreshold(),
                List.of());
    }
}
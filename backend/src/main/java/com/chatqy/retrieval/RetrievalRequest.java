package com.chatqy.retrieval;

import java.util.List;
import java.util.Objects;

/**
 * 一次检索请求，所有参数都已解析完成。
 *
 * <p>通用会话不传 speakerScopes（null）时全库检索；带人设会话传入该群友映射的
 * {@link SpeakerScope} 列表后，只检索这些 (corpus_id, speaker) 组合对应的切片。
 * 非 null 但为空的列表表示“启用了人设范围限定但没有任何映射”，应直接返回空结果，不能回退全库。</p>
 */
public record RetrievalRequest(
        String query,
        int topK,
        double similarityThreshold,
        List<String> speakers,
        List<SpeakerScope> speakerScopes) {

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
        speakerScopes = speakerScopes == null ? null : speakerScopes.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    public RetrievalRequest(
            String query,
            int topK,
            double similarityThreshold,
            List<String> speakers) {
        this(query, topK, similarityThreshold, speakers, null);
    }

    /** 是否启用了人设范围限定；启用后即使 scope 列表为空也不会回退全库。 */
    public boolean restrictedToPersona() {
        return speakerScopes != null;
    }

    public static RetrievalRequest withDefaults(String query, RetrievalOptions defaults) {
        Objects.requireNonNull(defaults, "defaults 不能为空");
        return new RetrievalRequest(
                query,
                defaults.topK(),
                defaults.similarityThreshold(),
                List.of(),
                null);
    }
}
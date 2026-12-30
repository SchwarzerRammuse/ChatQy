package com.chatqy.retrieval;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder.Op;
import org.springframework.stereotype.Service;

/**
 * 基于 Spring AI VectorStore 的切片向量召回。
 *
 * <p>这里只负责第一阶段 dense 召回：把问题交给 VectorStore 做 embedding 和 Qdrant 相似度检索，
 * 并把 Qdrant payload 转回业务侧的 RetrievedChunk。通用会话在整库（所有语料）内召回；
 * 带人设会话传入 speakerScopes 后，只召回该群友映射的 (corpus_id, speaker) 组合对应的切片。</p>
 */
@Service
public class ChunkRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(ChunkRetrievalService.class);

    private static final ZoneId CHAT_ZONE = ZoneId.of("Asia/Shanghai");

    private final VectorStore vectorStore;
    private final RetrievalOptions defaults;

    public ChunkRetrievalService(VectorStore vectorStore, RetrievalOptions defaults) {
        this.vectorStore = Objects.requireNonNull(vectorStore, "vectorStore 不能为空");
        this.defaults = Objects.requireNonNull(defaults, "defaults 不能为空");
    }

    /** 使用全局默认参数在全库检索。 */
    public List<RetrievedChunk> search(String query) {
        return search(RetrievalRequest.withDefaults(query, defaults));
    }

    public List<RetrievedChunk> search(RetrievalRequest request) {
        Objects.requireNonNull(request, "request 不能为空");

        if (request.restrictedToPersona() && request.speakerScopes().isEmpty()) {
            log.info("人设会话没有任何发言人映射，向量召回直接返回空");
            return List.of();
        }

        SearchRequest.Builder searchBuilder = SearchRequest.builder()
                .query(request.query())
                .topK(request.topK())
                .similarityThreshold(request.similarityThreshold());
        if (request.restrictedToPersona()) {
            searchBuilder.filterExpression(personaScopeFilter(request.speakerScopes()));
        } else if (!request.speakers().isEmpty()) {
            FilterExpressionBuilder filterBuilder = new FilterExpressionBuilder();
            searchBuilder.filterExpression(
                    filterBuilder.in("speakers", List.copyOf(request.speakers())).build());
        }

        List<Document> documents;
        try {
            documents = vectorStore.similaritySearch(searchBuilder.build());
        } catch (RuntimeException ex) {
            throw new RetrievalException(
                    "向量召回失败，topK=" + request.topK(), ex);
        }
        if (documents == null || documents.isEmpty()) {
            log.info("向量召回无结果：topK={}，personaScoped={}",
                    request.topK(), request.restrictedToPersona());
            return List.of();
        }

        List<RetrievedChunk> results = documents.stream()
                .map(this::toRetrievedChunk)
                .toList();
        log.info("向量召回完成：topK={}，命中={}，personaScoped={}",
                request.topK(), results.size(), request.restrictedToPersona());
        return results;
    }

    /** 把多个 (corpus_id, speaker) 映射组合成 OR 过滤：每个组合内部 AND(corpus_id, speakers IN [speaker])。 */
    private static org.springframework.ai.vectorstore.filter.Filter.Expression personaScopeFilter(
            List<SpeakerScope> scopes) {
        FilterExpressionBuilder builder = new FilterExpressionBuilder();
        Op combined = null;
        for (SpeakerScope scope : scopes) {
            Op one = builder.and(
                    builder.eq("corpus_id", Math.toIntExact(scope.corpusId())),
                    builder.in("speakers", List.of(scope.speaker())));
            combined = combined == null ? one : builder.or(combined, one);
        }
        return builder.group(Objects.requireNonNull(combined, "scopes 不能为空")).build();
    }

    private RetrievedChunk toRetrievedChunk(Document document) {
        Map<String, Object> metadata = document.getMetadata();
        try {
            int chunkId = intValue(metadata, "chunk_id");
            int corpusId = intValue(metadata, "corpus_id");
            int chunkIndex = intValue(metadata, "chunk_index");
            int tokenCount = intValue(metadata, "token_count");
            long startEpoch = longValue(metadata, "start_ts");
            long endEpoch = longValue(metadata, "end_ts");
            List<String> speakers = stringList(metadata.get("speakers"));
            double score = document.getScore() == null ? 0.0 : document.getScore();

            return new RetrievedChunk(
                    document.getId(),
                    chunkId,
                    corpusId,
                    chunkIndex,
                    document.getText(),
                    tokenCount,
                    speakers,
                    LocalDateTime.ofInstant(Instant.ofEpochSecond(startEpoch), CHAT_ZONE),
                    LocalDateTime.ofInstant(Instant.ofEpochSecond(endEpoch), CHAT_ZONE),
                    score);
        } catch (RuntimeException ex) {
            throw new RetrievalException(
                    "Qdrant 返回切片元数据不合法，pointId=" + document.getId(), ex);
        }
    }

    private static int intValue(Map<String, Object> metadata, String key) {
        return Math.toIntExact(longValue(metadata, key));
    }

    private static long longValue(Map<String, Object> metadata, String key) {
        Object value = metadata.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("缺少数值元数据字段: " + key);
    }

    private static List<String> stringList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof Collection<?> collection) {
            return collection.stream()
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .toList();
        }
        return List.of(String.valueOf(value));
    }
}
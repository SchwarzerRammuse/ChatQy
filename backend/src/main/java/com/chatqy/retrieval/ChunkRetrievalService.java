package com.chatqy.retrieval;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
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
import org.springframework.stereotype.Service;

/**
 * 基于 Spring AI VectorStore 的切片向量召回。
 *
 * <p>这里只负责第一阶段的 dense 召回：把问题交给 VectorStore 做 embedding 和 Qdrant 相似度检索，
 * 并把 Qdrant payload 转回业务侧的 RetrievedChunk。
 * 后续的阈值、rerank、token 预算、引用和生成都在上层组合，不塞进这个类。</p>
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

    /** 使用全局默认参数检索。 */
    public List<RetrievedChunk> search(long corpusId, String query) {
        return search(RetrievalRequest.withDefaults(corpusId, query, defaults));
    }

    public List<RetrievedChunk> search(RetrievalRequest request) {
        Objects.requireNonNull(request, "request 不能为空");

        FilterExpressionBuilder filterBuilder = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op filter = filterBuilder.eq(
                "corpus_id", Math.toIntExact(request.corpusId()));
        if (!request.speakers().isEmpty()) {
            List<Object> speakerValues = new ArrayList<>(request.speakers());
            filter = filterBuilder.and(filter, filterBuilder.in("speakers", speakerValues));
        }

        SearchRequest searchRequest = SearchRequest.builder()
                .query(request.query())
                .topK(request.topK())
                .similarityThreshold(request.similarityThreshold())
                .filterExpression(filter.build())
                .build();

        List<Document> documents;
        try {
            documents = vectorStore.similaritySearch(searchRequest);
        } catch (RuntimeException ex) {
            throw new RetrievalException(
                    "向量召回失败，corpusId=" + request.corpusId() + "，topK=" + request.topK(), ex);
        }
        if (documents == null || documents.isEmpty()) {
            log.info("向量召回无结果：corpusId={}，topK={}", request.corpusId(), request.topK());
            return List.of();
        }

        List<RetrievedChunk> results = documents.stream()
                .map(this::toRetrievedChunk)
                .toList();
        log.info("向量召回完成：corpusId={}，topK={}，命中={}",
                request.corpusId(), request.topK(), results.size());
        return results;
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

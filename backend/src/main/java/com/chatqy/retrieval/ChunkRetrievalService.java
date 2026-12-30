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
 * 并把 Qdrant payload 转回业务侧的 RetrievedChunk。召回默认在整个知识库（所有语料）内进行，
 * corpus_id 仅保留在 payload 中用于引用来源与语料删除，不再作为过滤条件。</p>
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

        SearchRequest.Builder searchBuilder = SearchRequest.builder()
                .query(request.query())
                .topK(request.topK())
                .similarityThreshold(request.similarityThreshold());
        if (!request.speakers().isEmpty()) {
            FilterExpressionBuilder filterBuilder = new FilterExpressionBuilder();
            List<Object> speakerValues = new ArrayList<>(request.speakers());
            searchBuilder.filterExpression(
                    filterBuilder.in("speakers", speakerValues).build());
        }

        List<Document> documents;
        try {
            documents = vectorStore.similaritySearch(searchBuilder.build());
        } catch (RuntimeException ex) {
            throw new RetrievalException(
                    "全库向量召回失败，topK=" + request.topK(), ex);
        }
        if (documents == null || documents.isEmpty()) {
            log.info("全库向量召回无结果：topK={}", request.topK());
            return List.of();
        }

        List<RetrievedChunk> results = documents.stream()
                .map(this::toRetrievedChunk)
                .toList();
        log.info("全库向量召回完成：topK={}，命中={}", request.topK(), results.size());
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
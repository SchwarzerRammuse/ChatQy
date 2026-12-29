package com.chatqy.indexing;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 把 MySQL 中 pending 的切片向量化并写入 Qdrant。
 *
 * <p>向量化和写入 Qdrant 交给 Spring AI 的 EmbeddingModel 与 QdrantVectorStore：
 * - Document 的 id 使用 ChunkPointIds 生成的确定性 UUID；
 * - Document 正文（config 中 content-field-name=text）写入 Qdrant 的 text payload；
 * - metadata 写入 chunk_id / corpus_id / chunk_index / token_count / speakers / start_ts / end_ts；
 * - 分批处理，每批成功 upsert 后再把 MySQL 切片状态改为 indexed 并回填 qdrant_point_id。</p>
 *
 * <p>这里故意不包一个大数据库事务：外部 API 和 Qdrant 不支持回滚；
 * 每批成功后再更新 MySQL，失败批次标记 failed，重试时用同一个 UUID 覆盖 Qdrant 点，保证幂等。</p>
 */
@Service
public class ChunkVectorIndexService {

    private static final Logger log = LoggerFactory.getLogger(ChunkVectorIndexService.class);

    private static final ZoneId CHAT_ZONE = ZoneId.of("Asia/Shanghai");

    private final ChunkIndexRepository repository;
    private final VectorStore vectorStore;
    private final int batchSize;

    public ChunkVectorIndexService(
            ChunkIndexRepository repository,
            VectorStore vectorStore,
            @Value("${chatqy.indexing.batch-size:32}") int batchSize) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize 必须大于 0");
        }
        this.repository = repository;
        this.vectorStore = vectorStore;
        this.batchSize = batchSize;
    }

    public VectorIndexResult indexPending(long corpusId) {
        if (corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }

        int indexed = 0;
        while (true) {
            List<ChunkIndexRecord> batch = repository.findPendingChunks(corpusId, batchSize);
            if (batch.isEmpty()) {
                break;
            }

            List<Document> documents = new ArrayList<>(batch.size());
            for (ChunkIndexRecord chunk : batch) {
                documents.add(toDocument(chunk));
            }

            try {
                vectorStore.add(documents);
            } catch (RuntimeException ex) {
                markFailedQuietly(batch, ex);
                throw new VectorIndexException(
                        "向量化写入 Qdrant 失败，corpusId=" + corpusId + "，batchSize=" + batch.size(), ex);
            }

            for (ChunkIndexRecord chunk : batch) {
                repository.markIndexed(chunk.id(), ChunkPointIds.forChunk(chunk.id()));
            }
            indexed += batch.size();
            log.info("语料 {} 向量化进度：本批 {} 条，累计 {} 条", corpusId, batch.size(), indexed);
        }
        return new VectorIndexResult(corpusId, indexed);
    }

    /** 将 failed 切片重置为 pending 后重试。 */
    public VectorIndexResult retryFailed(long corpusId) {
        if (corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        int reset = repository.resetFailedToPending(corpusId);
        log.info("语料 {} 重置 failed 切片 {} 条", corpusId, reset);
        return indexPending(corpusId);
    }

    public int batchSize() {
        return batchSize;
    }

    private Document toDocument(ChunkIndexRecord chunk) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        // Spring AI QdrantValueFactory 只把 Integer 写成数值；
        // Long 会被转成字符串，导致 Qdrant 数值过滤（如 corpus_id）匹配不上，所以这里显式用 int。
        metadata.put("chunk_id", Math.toIntExact(chunk.id()));
        metadata.put("corpus_id", Math.toIntExact(chunk.corpusId()));
        metadata.put("chunk_index", chunk.chunkIndex());
        metadata.put("token_count", chunk.tokenCount());
        metadata.put("speakers", chunk.speakers());
        metadata.put("start_ts", Math.toIntExact(chunk.startTime().atZone(CHAT_ZONE).toEpochSecond()));
        metadata.put("end_ts", Math.toIntExact(chunk.endTime().atZone(CHAT_ZONE).toEpochSecond()));
        return new Document(ChunkPointIds.forChunk(chunk.id()), chunk.text(), metadata);
    }

    private void markFailedQuietly(List<ChunkIndexRecord> batch, RuntimeException original) {
        for (ChunkIndexRecord chunk : batch) {
            try {
                repository.markFailed(chunk.id());
            } catch (RuntimeException markEx) {
                original.addSuppressed(markEx);
            }
        }
    }
}
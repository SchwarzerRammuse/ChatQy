package com.chatqy.indexing;

import java.util.List;

/** 切片向量化状态相关的 MySQL 操作。 */
public interface ChunkIndexRepository {

    /**
     * 查询指定语料下待向量化的切片（embedding_status = pending），按 chunk_index 排序。
     * 失败切片不会被反复取出，需要通过 retryFailed 显式重试。
     */
    List<ChunkIndexRecord> findPendingChunks(long corpusId, int limit);

    void markIndexed(long chunkId, String qdrantPointId);

    void markFailed(long chunkId);

    /** 把指定语料下的 failed 切片重置为 pending，返回重置数量。 */
    int resetFailedToPending(long corpusId);
}
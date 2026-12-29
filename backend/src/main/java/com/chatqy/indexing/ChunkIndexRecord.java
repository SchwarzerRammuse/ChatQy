package com.chatqy.indexing;

import java.time.LocalDateTime;
import java.util.List;

/** 待向量化切片在 MySQL 中的读取视图。 */
public record ChunkIndexRecord(
        long id,
        long corpusId,
        int chunkIndex,
        String text,
        int tokenCount,
        LocalDateTime startTime,
        LocalDateTime endTime,
        List<String> speakers,
        String qdrantPointId,
        String embeddingStatus) {

    public ChunkIndexRecord {
        speakers = speakers == null ? List.of() : List.copyOf(speakers);
    }
}
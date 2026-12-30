package com.chatqy.manage;

import java.time.LocalDateTime;
import java.util.List;

/** 管理端切片列表项。 */
public record ChunkSummary(
        long id,
        long corpusId,
        int chunkIndex,
        String text,
        int tokenCount,
        List<String> speakers,
        LocalDateTime startTime,
        LocalDateTime endTime,
        String embeddingStatus,
        String qdrantPointId) {
}
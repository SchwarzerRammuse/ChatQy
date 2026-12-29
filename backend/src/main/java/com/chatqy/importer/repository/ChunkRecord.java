package com.chatqy.importer.repository;

import java.time.LocalDateTime;
import java.util.List;

/** 对应 chunk 表的一行（不含数据库自增 id 和 corpus_id）。 */
public record ChunkRecord(
        int chunkIndex,
        String text,
        int tokenCount,
        LocalDateTime startTime,
        LocalDateTime endTime,
        List<String> speakers,
        List<Long> messageIds,
        String contentHash,
        String embeddingStatus) {

    public ChunkRecord {
        speakers = speakers == null ? List.of() : List.copyOf(speakers);
        messageIds = messageIds == null ? List.of() : List.copyOf(messageIds);
    }
}
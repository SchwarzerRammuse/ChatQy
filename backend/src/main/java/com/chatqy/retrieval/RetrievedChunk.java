package com.chatqy.retrieval;

import java.time.LocalDateTime;
import java.util.List;

/** 向量召回后交给上层（rerank、生成、引用展示）的切片结果。 */
public record RetrievedChunk(
        String pointId,
        long chunkId,
        long corpusId,
        int chunkIndex,
        String text,
        int tokenCount,
        List<String> speakers,
        LocalDateTime startTime,
        LocalDateTime endTime,
        double score) {

    public RetrievedChunk {
        speakers = speakers == null ? List.of() : List.copyOf(speakers);
    }
}

package com.chatqy.manage;

import java.time.LocalDateTime;

/** 某个语料的异步向量化任务状态。 */
public record IndexJobStatus(
        long corpusId,
        String state,
        Long processed,
        Integer expected,
        String errorMessage,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        ChunkStatusCounts chunkStats) {
}
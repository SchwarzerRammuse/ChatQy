package com.chatqy.evaluation;

import java.time.LocalDateTime;
import java.util.List;

/** 评测问题及其人工标记的期望切片。 */
public record EvaluationQuestionDetail(
        long id,
        long corpusId,
        String question,
        List<Long> expectedChunkIds,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
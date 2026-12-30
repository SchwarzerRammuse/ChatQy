package com.chatqy.evaluation;

import java.time.LocalDateTime;
import java.util.List;

/** 评测问题及其人工标记的期望切片（全库评测，不再绑定语料）。 */
public record EvaluationQuestionDetail(
        long id,
        String question,
        List<Long> expectedChunkIds,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
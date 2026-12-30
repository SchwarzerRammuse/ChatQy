package com.chatqy.evaluation;

import java.time.LocalDateTime;

/** evaluation_run 表一行。 */
public record EvaluationRunRow(
        long id,
        String batchId,
        long questionId,
        long corpusId,
        Long ranBy,
        String paramsJson,
        String metricsJson,
        String retrievedJson,
        LocalDateTime createdAt) {
}
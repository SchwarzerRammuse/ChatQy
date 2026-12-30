package com.chatqy.evaluation;

import java.util.List;
import java.util.Map;

/** 一次批量评测的结果。 */
public record EvaluationBatchResult(
        String batchId,
        int questionCount,
        Map<String, Object> params,
        List<AggregateMetric> aggregates,
        List<QuestionResult> results) {
}
package com.chatqy.evaluation;

import java.util.List;

/** 单个评测问题的运行结果（全库检索）。 */
public record QuestionResult(
        long runId,
        long questionId,
        String question,
        List<Long> expectedChunkIds,
        List<EvaluationMetrics.MetricAtK> metrics,
        List<RetrievedSnapshot> retrieved) {
}
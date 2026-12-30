package com.chatqy.evaluation;

import java.time.LocalDateTime;
import java.util.List;

/** 最近一次批量评测的汇总，供数据分析页展示 hit/recall/mrr。 */
public record LatestEvaluationSummary(
        String batchId,
        int questionCount,
        LocalDateTime finishedAt,
        List<AggregateMetric> aggregates) {

    public static LatestEvaluationSummary empty() {
        return new LatestEvaluationSummary(null, 0, null, List.of());
    }
}
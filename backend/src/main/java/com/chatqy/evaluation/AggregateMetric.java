package com.chatqy.evaluation;

/** 批量评测在某个 k 下的平均指标。 */
public record AggregateMetric(int k, double hit, double recall, double mrr, int questions) {
}
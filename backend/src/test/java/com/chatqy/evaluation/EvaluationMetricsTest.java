package com.chatqy.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class EvaluationMetricsTest {

    @Test
    void shouldComputeHitRecallMrrAtMultipleK() {
        List<Long> ranked = List.of(10L, 20L, 30L, 40L, 50L);
        Set<Long> expected = Set.of(30L, 50L, 99L);

        List<EvaluationMetrics.MetricAtK> metrics =
                EvaluationMetrics.compute(ranked, expected, List.of(1, 3, 5));

        assertThat(metrics).hasSize(3);
        // k=1: top1=10 未命中
        assertThat(metrics.get(0)).isEqualTo(new EvaluationMetrics.MetricAtK(1, 0.0, 0.0, 0.0));
        // k=3: 命中 30（排名3）和 50（排名5不在 k=3 内），recall=1/3，mrr=1/3
        assertThat(metrics.get(1)).isEqualTo(new EvaluationMetrics.MetricAtK(3, 1.0, 0.3333, 0.3333));
        // k=5: 命中 30、50，recall=2/3，mrr=1/3
        assertThat(metrics.get(2)).isEqualTo(new EvaluationMetrics.MetricAtK(5, 1.0, 0.6667, 0.3333));
    }

    @Test
    void shouldHandleNoHitsEmptyExpectedAndRanked() {
        List<EvaluationMetrics.MetricAtK> noHit =
                EvaluationMetrics.compute(List.of(1L, 2L), Set.of(3L), List.of(1, 2));
        assertThat(noHit).allMatch(m -> m.hit() == 0.0 && m.recall() == 0.0 && m.mrr() == 0.0);

        List<EvaluationMetrics.MetricAtK> emptyExpected =
                EvaluationMetrics.compute(List.of(1L), Set.of(), List.of(1));
        assertThat(emptyExpected.get(0).hit()).isZero();
        assertThat(emptyExpected.get(0).recall()).isZero();

        List<EvaluationMetrics.MetricAtK> emptyRanked =
                EvaluationMetrics.compute(List.of(), Set.of(1L), List.of(1));
        assertThat(emptyRanked.get(0).hit()).isZero();
        assertThat(emptyRanked.get(0).mrr()).isZero();
    }

    @Test
    void shouldRejectInvalidKs() {
        assertThatThrownBy(() -> EvaluationMetrics.compute(List.of(1L), Set.of(1L), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EvaluationMetrics.compute(List.of(1L), Set.of(1L), List.of(0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldFlattenMetrics() {
        var flat = EvaluationMetrics.flatten(List.of(new EvaluationMetrics.MetricAtK(1, 1.0, 0.5, 1.0)));
        assertThat(flat).containsEntry("hit@1", 1.0).containsEntry("recall@1", 0.5).containsEntry("mrr@1", 1.0);
    }
}
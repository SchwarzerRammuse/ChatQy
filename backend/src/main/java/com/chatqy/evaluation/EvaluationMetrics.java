package com.chatqy.evaluation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 检索评测指标（hit@k / recall@k / mrr@k）。
 *
 * <p>口径：期望切片集合为 expected；排名列表按检索/rerank 最终顺序给出。
 * - hit@k：TopK 中至少命中一个期望切片则为 1，否则 0；
 * - recall@k：TopK 命中的期望切片数 / 期望切片总数；
 * - mrr@k：第一个命中期望切片排名的倒数（未命中为 0）。</p>
 */
public final class EvaluationMetrics {

    public static final List<Integer> DEFAULT_KS = List.of(1, 3, 5);

    private EvaluationMetrics() {
    }

    public record MetricAtK(int k, double hit, double recall, double mrr) {
    }

    public static List<MetricAtK> compute(
            List<Long> rankedChunkIds, Set<Long> expectedChunkIds, List<Integer> ks) {
        if (ks == null || ks.isEmpty()) {
            throw new IllegalArgumentException("ks 不能为空");
        }
        List<Long> ranked = rankedChunkIds == null ? List.of() : rankedChunkIds;
        Set<Long> expected = expectedChunkIds == null ? Set.of() : expectedChunkIds;
        List<MetricAtK> results = new ArrayList<>(ks.size());
        for (int k : ks) {
            if (k <= 0) {
                throw new IllegalArgumentException("k 必须大于 0");
            }
            int limit = Math.min(k, ranked.size());
            int hitCount = 0;
            double reciprocalRank = 0.0;
            for (int i = 0; i < limit; i++) {
                Long chunkId = ranked.get(i);
                if (expected.contains(chunkId)) {
                    hitCount++;
                    if (reciprocalRank == 0.0) {
                        reciprocalRank = 1.0 / (i + 1);
                    }
                }
            }
            double hit = hitCount > 0 ? 1.0 : 0.0;
            double recall = expected.isEmpty() ? 0.0 : (double) hitCount / expected.size();
            results.add(new MetricAtK(k, round(hit), round(recall), round(reciprocalRank)));
        }
        return List.copyOf(results);
    }

    public static Map<String, Double> flatten(List<MetricAtK> metrics) {
        Map<String, Double> map = new LinkedHashMap<>();
        for (MetricAtK metric : metrics) {
            map.put("hit@" + metric.k(), metric.hit());
            map.put("recall@" + metric.k(), metric.recall());
            map.put("mrr@" + metric.k(), metric.mrr());
        }
        return map;
    }

    private static double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
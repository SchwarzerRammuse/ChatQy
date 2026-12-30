package com.chatqy.evaluation;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.chatqy.manage.ManageRepository;
import com.chatqy.manage.ManageResourceNotFoundException;
import com.chatqy.retrieval.ChunkSearchService;
import com.chatqy.retrieval.RerankedChunk;
import com.chatqy.retrieval.RetrievalRequest;
import com.chatqy.runtime.EffectiveParams;
import com.chatqy.runtime.RuntimeConfigService;

import tools.jackson.databind.json.JsonMapper;

/** 测试集评测：维护问题与期望切片，执行检索/rerank 并计算 hit/recall/mrr。 */
@Service
public class EvaluationService {

    private static final int MAX_QUESTION_LENGTH = 2000;
    private static final int TEXT_PREVIEW_LENGTH = 180;

    private final EvaluationRepository repository;
    private final ManageRepository manageRepository;
    private final RuntimeConfigService runtimeConfigService;
    private final ChunkSearchService chunkSearchService;

    public EvaluationService(
            EvaluationRepository repository,
            ManageRepository manageRepository,
            RuntimeConfigService runtimeConfigService,
            ChunkSearchService chunkSearchService) {
        this.repository = Objects.requireNonNull(repository, "repository 不能为空");
        this.manageRepository = Objects.requireNonNull(manageRepository, "manageRepository 不能为空");
        this.runtimeConfigService = Objects.requireNonNull(runtimeConfigService, "runtimeConfigService 不能为空");
        this.chunkSearchService = Objects.requireNonNull(chunkSearchService, "chunkSearchService 不能为空");
    }

    public List<EvaluationQuestionDetail> listQuestions(Long corpusId) {
        if (corpusId != null && corpusId <= 0) {
            throw new IllegalArgumentException("corpusId 必须大于 0");
        }
        return repository.listQuestions(corpusId);
    }

    public EvaluationQuestionDetail getQuestion(long questionId) {
        return repository.findQuestion(questionId)
                .orElseThrow(() -> new ManageResourceNotFoundException("评测问题不存在: " + questionId));
    }

    public EvaluationQuestionDetail createQuestion(
            long corpusId, String question, List<Long> expectedChunkIds, long createdBy) {
        validateCorpusExists(corpusId);
        String normalizedQuestion = validateQuestion(question);
        List<Long> expected = validateExpectedChunks(corpusId, expectedChunkIds);
        long id = repository.createQuestion(corpusId, normalizedQuestion, expected, createdBy);
        return getQuestion(id);
    }

    public EvaluationQuestionDetail updateQuestion(
            long questionId, String question, List<Long> expectedChunkIds) {
        EvaluationQuestionDetail existing = getQuestion(questionId);
        String normalizedQuestion = validateQuestion(question);
        List<Long> expected = validateExpectedChunks(existing.corpusId(), expectedChunkIds);
        repository.updateQuestion(questionId, normalizedQuestion, expected);
        return getQuestion(questionId);
    }

    public void deleteQuestion(long questionId) {
        getQuestion(questionId);
        repository.deleteQuestion(questionId);
    }

    public EvaluationBatchResult runQuestions(List<Long> questionIds, Long corpusId, long ranBy) {
        if (ranBy <= 0) {
            throw new IllegalArgumentException("ranBy 必须大于 0");
        }
        List<EvaluationQuestionDetail> questions;
        if (questionIds != null && !questionIds.isEmpty()) {
            questions = new ArrayList<>();
            for (Long id : questionIds) {
                if (id == null) {
                    continue;
                }
                EvaluationQuestionDetail detail = getQuestion(id);
                if (corpusId != null && detail.corpusId() != corpusId) {
                    throw new IllegalArgumentException("问题 " + id + " 不属于语料 " + corpusId);
                }
                questions.add(detail);
            }
        } else {
            questions = new ArrayList<>(listQuestions(corpusId));
            questions.sort((a, b) -> Long.compare(a.id(), b.id()));
        }
        if (questions.isEmpty()) {
            throw new IllegalArgumentException("没有可评测的问题，请先创建测试问题并标记期望切片");
        }
        for (EvaluationQuestionDetail question : questions) {
            if (question.expectedChunkIds().isEmpty()) {
                throw new IllegalArgumentException("评测问题 " + question.id() + " 还没有标记期望切片");
            }
        }

        EffectiveParams params = runtimeConfigService.resolveGlobal();
        Map<String, Object> paramSnapshot = new LinkedHashMap<>();
        paramSnapshot.put("candidate_top_k", params.candidateTopK());
        paramSnapshot.put("similarity_threshold", params.similarityThreshold());
        paramSnapshot.put("rerank_top_n", params.rerankTopN());
        paramSnapshot.put("context_max_tokens", params.contextMaxTokens());
        paramSnapshot.put("context_max_chunks", params.contextMaxChunks());

        String batchId = UUID.randomUUID().toString();
        List<PendingRun> pendingRuns = new ArrayList<>(questions.size());
        for (EvaluationQuestionDetail question : questions) {
            RetrievalRequest request = new RetrievalRequest(
                    question.corpusId(),
                    question.question(),
                    params.candidateTopK(),
                    params.similarityThreshold(),
                    List.of());
            List<RerankedChunk> ranked = chunkSearchService.search(request, params.rerankTopN());
            List<Long> rankedIds = ranked.stream().map(item -> item.chunk().chunkId()).toList();
            List<EvaluationMetrics.MetricAtK> metrics = EvaluationMetrics.compute(
                    rankedIds,
                    Set.copyOf(question.expectedChunkIds()),
                    EvaluationMetrics.DEFAULT_KS);
            List<RetrievedSnapshot> snapshots = new ArrayList<>(ranked.size());
            int rank = 1;
            for (RerankedChunk item : ranked) {
                snapshots.add(new RetrievedSnapshot(
                        rank++,
                        item.chunk().chunkId(),
                        item.chunk().chunkIndex(),
                        item.chunk().speakers(),
                        item.chunk().score(),
                        item.rerankScore(),
                        preview(item.chunk().text())));
            }
            pendingRuns.add(new PendingRun(question, metrics, snapshots));
        }

        List<QuestionResult> results = new ArrayList<>(pendingRuns.size());
        for (PendingRun pending : pendingRuns) {
            String metricsJson = toJson(pending.metrics());
            String retrievedJson = toJson(pending.snapshots());
            String paramsJson = toJson(paramSnapshot);
            long runId = repository.insertRun(
                    batchId,
                    pending.question().id(),
                    pending.question().corpusId(),
                    ranBy,
                    paramsJson,
                    metricsJson,
                    retrievedJson);
            results.add(new QuestionResult(
                    runId,
                    pending.question().id(),
                    pending.question().corpusId(),
                    pending.question().question(),
                    pending.question().expectedChunkIds(),
                    pending.metrics(),
                    pending.snapshots()));
        }

        return new EvaluationBatchResult(
                batchId,
                results.size(),
                paramSnapshot,
                aggregate(results),
                results);
    }

    public QuestionResult runSingle(long questionId, long ranBy) {
        EvaluationBatchResult batch = runQuestions(List.of(questionId), null, ranBy);
        return batch.results().get(0);
    }

    public LatestEvaluationSummary latestSummary() {
        var batchIdOpt = repository.findLatestBatchId();
        if (batchIdOpt.isEmpty()) {
            return LatestEvaluationSummary.empty();
        }
        String batchId = batchIdOpt.get();
        List<EvaluationRunRow> rows = repository.listRunsByBatch(batchId);
        if (rows.isEmpty()) {
            return LatestEvaluationSummary.empty();
        }
        Map<Integer, double[]> sums = new LinkedHashMap<>();
        for (int k : EvaluationMetrics.DEFAULT_KS) {
            sums.put(k, new double[] {0, 0, 0});
        }
        int count = 0;
        LocalDateTime finishedAt = null;
        for (EvaluationRunRow row : rows) {
            EvaluationMetrics.MetricAtK[] metrics = fromJsonMetrics(row.metricsJson());
            if (metrics == null) {
                continue;
            }
            count++;
            if (finishedAt == null || (row.createdAt() != null && row.createdAt().isAfter(finishedAt))) {
                finishedAt = row.createdAt();
            }
            for (EvaluationMetrics.MetricAtK metric : metrics) {
                double[] acc = sums.computeIfAbsent(metric.k(), ignored -> new double[] {0, 0, 0});
                acc[0] += metric.hit();
                acc[1] += metric.recall();
                acc[2] += metric.mrr();
            }
        }
        if (count == 0) {
            return LatestEvaluationSummary.empty();
        }
        List<AggregateMetric> aggregates = new ArrayList<>();
        for (Map.Entry<Integer, double[]> entry : sums.entrySet()) {
            double[] acc = entry.getValue();
            aggregates.add(new AggregateMetric(
                    entry.getKey(),
                    round(acc[0] / count),
                    round(acc[1] / count),
                    round(acc[2] / count),
                    count));
        }
        return new LatestEvaluationSummary(batchId, count, finishedAt, aggregates);
    }

    private static List<AggregateMetric> aggregate(List<QuestionResult> results) {
        Map<Integer, double[]> sums = new LinkedHashMap<>();
        for (QuestionResult result : results) {
            for (EvaluationMetrics.MetricAtK metric : result.metrics()) {
                double[] acc = sums.computeIfAbsent(metric.k(), ignored -> new double[] {0, 0, 0});
                acc[0] += metric.hit();
                acc[1] += metric.recall();
                acc[2] += metric.mrr();
            }
        }
        int count = results.size();
        List<AggregateMetric> aggregates = new ArrayList<>();
        for (Map.Entry<Integer, double[]> entry : sums.entrySet()) {
            double[] acc = entry.getValue();
            aggregates.add(new AggregateMetric(
                    entry.getKey(),
                    round(acc[0] / count),
                    round(acc[1] / count),
                    round(acc[2] / count),
                    count));
        }
        return aggregates;
    }

    private void validateCorpusExists(long corpusId) {
        if (corpusId <= 0 || !manageRepository.corpusExists(corpusId)) {
            throw new ManageResourceNotFoundException("语料不存在: " + corpusId);
        }
    }

    private List<Long> validateExpectedChunks(long corpusId, List<Long> expectedChunkIds) {
        if (expectedChunkIds == null || expectedChunkIds.isEmpty()) {
            throw new IllegalArgumentException("至少标记一个期望命中的切片");
        }
        List<Long> distinct = expectedChunkIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (distinct.isEmpty()) {
            throw new IllegalArgumentException("至少标记一个期望命中的切片");
        }
        if (!manageRepository.chunksBelongToCorpus(corpusId, distinct)) {
            throw new IllegalArgumentException("存在不属于该语料或不存在的切片 id");
        }
        return distinct;
    }

    private static String validateQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("问题不能为空");
        }
        String trimmed = question.trim();
        if (trimmed.length() > MAX_QUESTION_LENGTH) {
            throw new IllegalArgumentException("问题长度不能超过 " + MAX_QUESTION_LENGTH);
        }
        return trimmed;
    }

    private static String preview(String text) {
        if (text == null) {
            return "";
        }
        String stripped = text.strip();
        if (stripped.length() <= TEXT_PREVIEW_LENGTH) {
            return stripped;
        }
        return stripped.substring(0, TEXT_PREVIEW_LENGTH) + "…";
    }

    private static String toJson(Object value) {
        try {
            return JsonMapper.shared().writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("序列化评测结果 JSON 失败", ex);
        }
    }

    private static EvaluationMetrics.MetricAtK[] fromJsonMetrics(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JsonMapper.shared().readValue(json, EvaluationMetrics.MetricAtK[].class);
        } catch (Exception ex) {
            throw new IllegalStateException("解析 evaluation_run.metrics_json 失败", ex);
        }
    }

    private static double round(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }

    private record PendingRun(
            EvaluationQuestionDetail question,
            List<EvaluationMetrics.MetricAtK> metrics,
            List<RetrievedSnapshot> snapshots) {
    }
}
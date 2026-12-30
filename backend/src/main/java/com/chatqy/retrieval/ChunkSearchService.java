package com.chatqy.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.chatqy.rerank.RerankClient;
import com.chatqy.rerank.RerankException;
import com.chatqy.rerank.RerankItem;
import com.chatqy.rerank.RerankOptions;

/**
 * 混合检索流水线：
 * dense 向量召回 + MySQL 关键词召回 -> RRF 融合取前 candidateTopK 条 -> rerank 精排
 * -> 丢弃低于 rerank.min_score 的候选 -> 最多保留 topN 条。
 *
 * <p>关键词分支失败时降级为仅向量召回并记录 WARN，不阻塞回答；rerank 失败仍直接抛 RerankException。
 * 带人设会话的两个召回分支都使用相同的 (corpus_id, speaker) 范围限定。</p>
 */
@Service
public class ChunkSearchService {

    private static final Logger log = LoggerFactory.getLogger(ChunkSearchService.class);

    private final ChunkRetrievalService retrievalService;
    private final KeywordRetriever keywordRetriever;
    private final RerankClient rerankClient;
    private final RerankOptions options;
    private final RetrievalOptions retrievalDefaults;

    public ChunkSearchService(
            ChunkRetrievalService retrievalService,
            KeywordRetriever keywordRetriever,
            RerankClient rerankClient,
            RerankOptions options,
            RetrievalOptions retrievalDefaults) {
        this.retrievalService = Objects.requireNonNull(retrievalService, "retrievalService 不能为空");
        this.keywordRetriever = Objects.requireNonNull(keywordRetriever, "keywordRetriever 不能为空");
        this.rerankClient = Objects.requireNonNull(rerankClient, "rerankClient 不能为空");
        this.options = Objects.requireNonNull(options, "options 不能为空");
        this.retrievalDefaults = Objects.requireNonNull(retrievalDefaults, "retrievalDefaults 不能为空");
    }

    /** 使用默认候选数与 topN 在全库执行混合召回 + rerank。 */
    public List<RerankedChunk> search(String query) {
        return searchWithTrace(query).chunks();
    }

    /** 使用默认候选参数，在指定人设范围（null=全库，空列表=无结果）内执行混合召回 + rerank。 */
    public List<RerankedChunk> search(String query, List<SpeakerScope> speakerScopes) {
        return searchWithTrace(query, speakerScopes).chunks();
    }

    /** 使用调用方传入的粗召回参数与 topN，rerank 最低分使用默认配置。 */
    public List<RerankedChunk> search(RetrievalRequest coarseRequest, int topN) {
        return searchWithTrace(coarseRequest, topN).chunks();
    }

    /**
     * 混合检索主入口。
     *
     * @param coarseRequest 查询、dense topK/阈值、可选的人设/发言人过滤
     * @param topN          rerank 后最多保留条数
     * @param minScore      rerank 最低分阈值（低于该分丢弃；0 表示不过滤）
     */
    public List<RerankedChunk> search(RetrievalRequest coarseRequest, int topN, double minScore) {
        return searchWithTrace(coarseRequest, topN, minScore).chunks();
    }

    public SearchOutcome searchWithTrace(String query) {
        RetrievalRequest coarseRequest = new RetrievalRequest(
                query,
                options.candidateTopK(),
                retrievalDefaults.similarityThreshold(),
                List.of(),
                null);
        return searchWithTrace(coarseRequest, options.topN(), options.minScore());
    }

    public SearchOutcome searchWithTrace(String query, List<SpeakerScope> speakerScopes) {
        RetrievalRequest coarseRequest = new RetrievalRequest(
                query,
                options.candidateTopK(),
                retrievalDefaults.similarityThreshold(),
                List.of(),
                speakerScopes);
        return searchWithTrace(coarseRequest, options.topN(), options.minScore());
    }

    public SearchOutcome searchWithTrace(RetrievalRequest coarseRequest, int topN) {
        return searchWithTrace(coarseRequest, topN, options.minScore());
    }

    /** 混合检索主入口（带完整中间链路）。 */
    public SearchOutcome searchWithTrace(RetrievalRequest coarseRequest, int topN, double minScore) {
        Objects.requireNonNull(coarseRequest, "coarseRequest 不能为空");
        if (topN <= 0) {
            throw new IllegalArgumentException("topN 必须大于 0");
        }
        if (Double.isNaN(minScore) || minScore < 0 || minScore > 1) {
            throw new IllegalArgumentException("minScore 必须在 [0, 1] 范围内");
        }
        long startNanos = System.nanoTime();
        if (coarseRequest.restrictedToPersona() && coarseRequest.speakerScopes().isEmpty()) {
            log.info("人设会话没有任何发言人映射，跳过混合检索");
            SearchTrace trace = new SearchTrace(
                    List.of(), List.of(), false, null, List.of(), List.of(), List.of(),
                    retrievalDefaults.keywordTopK(), retrievalDefaults.rrfK(), elapsedMs(startNanos),
                    "人设会话没有发言人映射，跳过混合检索");
            return new SearchOutcome(List.of(), trace);
        }

        List<RetrievedChunk> denseCandidates = retrievalService.search(coarseRequest);
        KeywordOutcome keywordOutcome = keywordSearch(coarseRequest);
        List<RetrievedChunk> keywordCandidates = keywordOutcome.candidates();

        List<FusedCandidate> candidates = fuse(
                denseCandidates,
                keywordCandidates,
                retrievalDefaults.rrfK(),
                coarseRequest.topK());
        List<SearchTrace.FusedCandidate> fusedTraces = toFusedTraces(candidates);
        if (candidates.isEmpty()) {
            log.info("混合召回无候选，跳过 rerank");
            SearchTrace trace = new SearchTrace(
                    denseCandidates, keywordCandidates,
                    keywordOutcome.degraded(), keywordOutcome.error(),
                    fusedTraces, List.of(), List.of(),
                    retrievalDefaults.keywordTopK(), retrievalDefaults.rrfK(), elapsedMs(startNanos),
                    "混合召回无候选，跳过 rerank");
            return new SearchOutcome(List.of(), trace);
        }

        List<String> documents = candidates.stream()
                .map(candidate -> candidate.chunk().text())
                .toList();
        List<RerankItem> reranked = rerankClient.rerank(coarseRequest.query(), documents, topN);
        if (reranked == null || reranked.isEmpty()) {
            SearchTrace trace = new SearchTrace(
                    denseCandidates, keywordCandidates,
                    keywordOutcome.degraded(), keywordOutcome.error(),
                    fusedTraces, List.of(), List.of(),
                    retrievalDefaults.keywordTopK(), retrievalDefaults.rrfK(), elapsedMs(startNanos),
                    "rerank 返回空结果");
            return new SearchOutcome(List.of(), trace);
        }

        List<RerankedChunk> results = new ArrayList<>();
        List<SearchTrace.RerankCandidate> rerankTraces = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        int filteredOut = 0;
        int rerankRank = 1;
        int rerankOrder = 0;
        for (RerankItem item : reranked) {
            rerankOrder++;
            int index = item.index();
            if (index < 0 || index >= candidates.size()) {
                throw new RerankException("rerank 返回的 index 越界: " + index);
            }
            if (!seen.add(index)) {
                throw new RerankException("rerank 返回重复的 index: " + index);
            }
            RetrievedChunk chunk = candidates.get(index).chunk();
            boolean kept = false;
            String dropReason = null;
            if (results.size() >= topN) {
                dropReason = "超出 topN";
            } else if (item.relevanceScore() < minScore) {
                filteredOut++;
                dropReason = "低于 rerank.minScore";
            } else {
                results.add(new RerankedChunk(
                        chunk,
                        item.relevanceScore(),
                        index + 1,
                        rerankRank++));
                kept = true;
            }
            rerankTraces.add(new SearchTrace.RerankCandidate(
                    chunk.chunkId(), chunk.corpusId(), chunk.chunkIndex(), chunk.text(), chunk.speakers(),
                    item.relevanceScore(), index + 1, rerankOrder, kept, dropReason));
        }

        long elapsed = elapsedMs(startNanos);
        log.info("混合检索 + rerank 完成：dense={}，keyword={}，融合候选={}，精排入库={}，低于阈值 {} 丢弃，"
                        + "minScore={}，耗时 {} ms",
                denseCandidates.size(), keywordCandidates.size(), candidates.size(),
                results.size(), filteredOut, minScore, elapsed);
        SearchTrace trace = new SearchTrace(
                denseCandidates, keywordCandidates,
                keywordOutcome.degraded(), keywordOutcome.error(),
                fusedTraces, rerankTraces, List.copyOf(results),
                retrievalDefaults.keywordTopK(), retrievalDefaults.rrfK(), elapsed, null);
        return new SearchOutcome(results, trace);
    }

    private List<SearchTrace.FusedCandidate> toFusedTraces(List<FusedCandidate> candidates) {
        List<SearchTrace.FusedCandidate> traces = new ArrayList<>(candidates.size());
        int rank = 1;
        for (FusedCandidate candidate : candidates) {
            RetrievedChunk chunk = candidate.chunk();
            traces.add(new SearchTrace.FusedCandidate(
                    chunk.chunkId(), chunk.corpusId(), chunk.chunkIndex(), chunk.text(), chunk.speakers(),
                    candidate.fusionScore(), candidate.denseRank(), candidate.keywordRank(), rank++));
        }
        return List.copyOf(traces);
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    private KeywordOutcome keywordSearch(RetrievalRequest request) {
        try {
            List<RetrievedChunk> candidates = keywordRetriever.search(
                    request.query(),
                    retrievalDefaults.keywordTopK(),
                    request.speakerScopes(),
                    request.speakers());
            return new KeywordOutcome(candidates == null ? List.of() : candidates, false, null);
        } catch (RuntimeException ex) {
            log.warn("关键词召回失败，降级为仅向量召回：{}", ex.getMessage());
            return new KeywordOutcome(List.of(), true, ex.getMessage());
        }
    }

    private record KeywordOutcome(List<RetrievedChunk> candidates, boolean degraded, String error) {
    }

    /**
     * RRF 融合：score = Σ 1/(rrfK + rank)，rank 从 1 开始；按融合分降序取前 limit 条。
     * 同一个 chunkId 只保留一条，优先保留 dense 分支的 RetrievedChunk（含 Qdrant pointId 与向量分）。
     */
    static List<FusedCandidate> fuse(
            List<RetrievedChunk> denseCandidates,
            List<RetrievedChunk> keywordCandidates,
            int rrfK,
            int limit) {
        if (rrfK <= 0) {
            throw new IllegalArgumentException("rrfK 必须大于 0");
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        Map<Long, Builder> byChunkId = new LinkedHashMap<>();
        if (denseCandidates != null) {
            int rank = 1;
            for (RetrievedChunk chunk : denseCandidates) {
                if (chunk == null) {
                    continue;
                }
                Builder builder = byChunkId.computeIfAbsent(
                        chunk.chunkId(), id -> new Builder(chunk));
                builder.addDense(rank++, rrfK);
            }
        }
        if (keywordCandidates != null) {
            int rank = 1;
            for (RetrievedChunk chunk : keywordCandidates) {
                if (chunk == null) {
                    continue;
                }
                Builder builder = byChunkId.computeIfAbsent(
                        chunk.chunkId(), id -> new Builder(chunk));
                builder.addKeyword(rank++, rrfK);
            }
        }
        List<FusedCandidate> fused = new ArrayList<>(byChunkId.size());
        for (Builder builder : byChunkId.values()) {
            fused.add(builder.build());
        }
        fused.sort(Comparator.comparingDouble(FusedCandidate::fusionScore).reversed()
                .thenComparingInt(candidate -> candidate.denseRank() == 0
                        ? Integer.MAX_VALUE : candidate.denseRank())
                .thenComparingInt(candidate -> candidate.keywordRank() == 0
                        ? Integer.MAX_VALUE : candidate.keywordRank())
                .thenComparingLong(candidate -> candidate.chunk().chunkId()));
        if (fused.size() > limit) {
            return List.copyOf(fused.subList(0, limit));
        }
        return List.copyOf(fused);
    }

    static final class Builder {
        private RetrievedChunk chunk;
        private double fusionScore;
        private int denseRank;
        private int keywordRank;

        Builder(RetrievedChunk firstChunk) {
            this.chunk = firstChunk;
        }

        void addDense(int rank, int rrfK) {
            this.denseRank = rank;
            this.fusionScore += 1.0 / (rrfK + rank);
        }

        void addKeyword(int rank, int rrfK) {
            this.keywordRank = rank;
            this.fusionScore += 1.0 / (rrfK + rank);
        }

        FusedCandidate build() {
            return new FusedCandidate(chunk, fusionScore, denseRank, keywordRank);
        }
    }

    record FusedCandidate(
            RetrievedChunk chunk,
            double fusionScore,
            int denseRank,
            int keywordRank) {
    }
}

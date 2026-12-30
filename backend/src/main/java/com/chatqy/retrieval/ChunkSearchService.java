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
        RetrievalRequest coarseRequest = new RetrievalRequest(
                query,
                options.candidateTopK(),
                retrievalDefaults.similarityThreshold(),
                List.of(),
                null);
        return search(coarseRequest, options.topN(), options.minScore());
    }

    /** 使用默认候选参数，在指定人设范围（null=全库，空列表=无结果）内执行混合召回 + rerank。 */
    public List<RerankedChunk> search(String query, List<SpeakerScope> speakerScopes) {
        RetrievalRequest coarseRequest = new RetrievalRequest(
                query,
                options.candidateTopK(),
                retrievalDefaults.similarityThreshold(),
                List.of(),
                speakerScopes);
        return search(coarseRequest, options.topN(), options.minScore());
    }

    /** 使用调用方传入的粗召回参数与 topN，rerank 最低分使用默认配置。 */
    public List<RerankedChunk> search(RetrievalRequest coarseRequest, int topN) {
        return search(coarseRequest, topN, options.minScore());
    }

    /**
     * 混合检索主入口。
     *
     * @param coarseRequest 查询、dense topK/阈值、可选的人设/发言人过滤
     * @param topN          rerank 后最多保留条数
     * @param minScore      rerank 最低分阈值（低于该分丢弃；0 表示不过滤）
     */
    public List<RerankedChunk> search(RetrievalRequest coarseRequest, int topN, double minScore) {
        Objects.requireNonNull(coarseRequest, "coarseRequest 不能为空");
        if (topN <= 0) {
            throw new IllegalArgumentException("topN 必须大于 0");
        }
        if (Double.isNaN(minScore) || minScore < 0 || minScore > 1) {
            throw new IllegalArgumentException("minScore 必须在 [0, 1] 范围内");
        }
        if (coarseRequest.restrictedToPersona() && coarseRequest.speakerScopes().isEmpty()) {
            log.info("人设会话没有任何发言人映射，跳过混合检索");
            return List.of();
        }

        long startNanos = System.nanoTime();
        List<RetrievedChunk> denseCandidates = retrievalService.search(coarseRequest);
        List<RetrievedChunk> keywordCandidates = keywordSearch(coarseRequest);

        List<FusedCandidate> candidates = fuse(
                denseCandidates,
                keywordCandidates,
                retrievalDefaults.rrfK(),
                coarseRequest.topK());
        if (candidates.isEmpty()) {
            log.info("混合召回无候选，跳过 rerank");
            return List.of();
        }

        List<String> documents = candidates.stream()
                .map(candidate -> candidate.chunk().text())
                .toList();
        List<RerankItem> reranked = rerankClient.rerank(coarseRequest.query(), documents, topN);
        if (reranked == null || reranked.isEmpty()) {
            return List.of();
        }

        List<RerankedChunk> results = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        int filteredOut = 0;
        int rerankRank = 1;
        for (RerankItem item : reranked) {
            if (results.size() >= topN) {
                break;
            }
            int index = item.index();
            if (index < 0 || index >= candidates.size()) {
                throw new RerankException("rerank 返回的 index 越界: " + index);
            }
            if (!seen.add(index)) {
                throw new RerankException("rerank 返回重复的 index: " + index);
            }
            if (item.relevanceScore() < minScore) {
                filteredOut++;
                continue;
            }
            results.add(new RerankedChunk(
                    candidates.get(index).chunk(),
                    item.relevanceScore(),
                    index + 1,
                    rerankRank++));
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        log.info("混合检索 + rerank 完成：dense={}，keyword={}，融合候选={}，精排入库={}，低于阈值 {} 丢弃，"
                        + "minScore={}，耗时 {} ms",
                denseCandidates.size(), keywordCandidates.size(), candidates.size(),
                results.size(), filteredOut, minScore, elapsedMs);
        return List.copyOf(results);
    }

    private List<RetrievedChunk> keywordSearch(RetrievalRequest request) {
        try {
            List<RetrievedChunk> candidates = keywordRetriever.search(
                    request.query(),
                    retrievalDefaults.keywordTopK(),
                    request.speakerScopes(),
                    request.speakers());
            return candidates == null ? List.of() : candidates;
        } catch (RuntimeException ex) {
            log.warn("关键词召回失败，降级为仅向量召回：{}", ex.getMessage());
            return List.of();
        }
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
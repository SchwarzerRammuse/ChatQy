package com.chatqy.retrieval;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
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
 * 检索流水线：向量粗召回 candidateTopK 条 -> rerank 精排 -> 返回 topN 条。
 *
 * <p>粗召回仍然交给 ChunkRetrievalService，rerank 只对少量候选逐条计算问题与切片的相关性，
 * 不直接扫描全库。rerank 失败时直接抛 RerankException，由更上层决定降级还是报错。</p>
 */
@Service
public class ChunkSearchService {

    private static final Logger log = LoggerFactory.getLogger(ChunkSearchService.class);

    private final ChunkRetrievalService retrievalService;
    private final RerankClient rerankClient;
    private final RerankOptions options;
    private final RetrievalOptions retrievalDefaults;

    public ChunkSearchService(
            ChunkRetrievalService retrievalService,
            RerankClient rerankClient,
            RerankOptions options,
            RetrievalOptions retrievalDefaults) {
        this.retrievalService = Objects.requireNonNull(retrievalService, "retrievalService 不能为空");
        this.rerankClient = Objects.requireNonNull(rerankClient, "rerankClient 不能为空");
        this.options = Objects.requireNonNull(options, "options 不能为空");
        this.retrievalDefaults = Objects.requireNonNull(retrievalDefaults, "retrievalDefaults 不能为空");
    }

    /** 使用默认候选数与 topN 执行 召回 + rerank。 */
    public List<RerankedChunk> search(long corpusId, String query) {
        RetrievalRequest coarseRequest = new RetrievalRequest(
                corpusId,
                query,
                options.candidateTopK(),
                retrievalDefaults.similarityThreshold(),
                List.of());
        return search(coarseRequest, options.topN());
    }

    /**
     * 使用指定的粗召回参数（含过滤条件和阈值），精排取前 topN 条。
     */
    public List<RerankedChunk> search(RetrievalRequest coarseRequest, int topN) {
        Objects.requireNonNull(coarseRequest, "coarseRequest 不能为空");
        if (topN <= 0) {
            throw new IllegalArgumentException("topN 必须大于 0");
        }

        long startNanos = System.nanoTime();
        List<RetrievedChunk> candidates = retrievalService.search(coarseRequest);
        if (candidates.isEmpty()) {
            log.info("粗召回无候选，跳过 rerank：corpusId={}", coarseRequest.corpusId());
            return List.of();
        }

        List<String> documents = candidates.stream()
                .map(RetrievedChunk::text)
                .toList();
        List<RerankItem> reranked = rerankClient.rerank(coarseRequest.query(), documents, topN);
        if (reranked == null || reranked.isEmpty()) {
            return List.of();
        }

        List<RerankedChunk> results = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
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
            results.add(new RerankedChunk(
                    candidates.get(index),
                    item.relevanceScore(),
                    index + 1,
                    rerankRank++));
        }

        long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
        log.info("召回 + rerank 完成：corpusId={}，粗召回 {} 条，精排返回 {} 条，耗时 {} ms",
                coarseRequest.corpusId(), candidates.size(), results.size(), elapsedMs);
        return List.copyOf(results);
    }
}
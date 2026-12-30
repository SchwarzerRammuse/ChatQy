package com.chatqy.retrieval;

import java.util.List;

/** 一次混合检索的完整中间数据，用于调试模式展示请求数据链路。 */
public record SearchTrace(
        List<RetrievedChunk> denseCandidates,
        List<RetrievedChunk> keywordCandidates,
        boolean keywordDegraded,
        String keywordError,
        List<FusedCandidate> fusedCandidates,
        List<RerankCandidate> rerankCandidates,
        List<RerankedChunk> finalCandidates,
        int keywordTopK,
        int rrfK,
        long elapsedMs,
        String skipReason) {

    public SearchTrace {
        denseCandidates = denseCandidates == null ? List.of() : List.copyOf(denseCandidates);
        keywordCandidates = keywordCandidates == null ? List.of() : List.copyOf(keywordCandidates);
        fusedCandidates = fusedCandidates == null ? List.of() : List.copyOf(fusedCandidates);
        rerankCandidates = rerankCandidates == null ? List.of() : List.copyOf(rerankCandidates);
        finalCandidates = finalCandidates == null ? List.of() : List.copyOf(finalCandidates);
    }

    public record FusedCandidate(
            long chunkId,
            long corpusId,
            int chunkIndex,
            String text,
            List<String> speakers,
            double fusionScore,
            int denseRank,
            int keywordRank,
            int coarseRank) {
    }

    public record RerankCandidate(
            long chunkId,
            long corpusId,
            int chunkIndex,
            String text,
            List<String> speakers,
            double rerankScore,
            int coarseRank,
            int rerankOrder,
            boolean kept,
            String dropReason) {
    }
}

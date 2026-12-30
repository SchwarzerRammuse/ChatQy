package com.chatqy.debug;

import java.util.List;

/**
 * 会话级调试链路：记录一次聊天请求从参数解析、混合检索、rerank、上下文组装到 prompt 与生成的完整数据。
 * 只在会话开启 debugEnabled 且请求来自管理员时采集并持久化。
 */
public record DebugTrace(
        RequestInfo request,
        RetrievalInfo retrieval,
        PromptInfo prompt,
        GenerationInfo generation) {

    public record RequestInfo(
            String question,
            String personaSender,
            List<ScopeInfo> speakerScopes,
            int historyCount,
            Integer candidateTopK,
            Double similarityThreshold,
            Integer keywordTopK,
            Integer rrfK,
            Integer rerankTopN,
            Double rerankMinScore,
            Integer contextMaxTokens,
            Integer contextMaxChunks) {
        public RequestInfo {
            speakerScopes = speakerScopes == null ? List.of() : List.copyOf(speakerScopes);
        }
    }

    public record ScopeInfo(long corpusId, String speaker) {
    }

    public record RetrievalInfo(
            List<ChunkInfo> denseCandidates,
            List<ChunkInfo> keywordCandidates,
            boolean keywordDegraded,
            String keywordError,
            List<FusedInfo> fusedCandidates,
            List<RerankInfo> rerankCandidates,
            List<RerankInfo> finalCandidates,
            List<ContextInfo> contextCandidates,
            String skipReason,
            long elapsedMs) {
        public RetrievalInfo {
            denseCandidates = denseCandidates == null ? List.of() : List.copyOf(denseCandidates);
            keywordCandidates = keywordCandidates == null ? List.of() : List.copyOf(keywordCandidates);
            fusedCandidates = fusedCandidates == null ? List.of() : List.copyOf(fusedCandidates);
            rerankCandidates = rerankCandidates == null ? List.of() : List.copyOf(rerankCandidates);
            finalCandidates = finalCandidates == null ? List.of() : List.copyOf(finalCandidates);
            contextCandidates = contextCandidates == null ? List.of() : List.copyOf(contextCandidates);
        }
    }

    public record ChunkInfo(
            long chunkId,
            long corpusId,
            int chunkIndex,
            String text,
            List<String> speakers,
            double score) {
        public ChunkInfo {
            speakers = speakers == null ? List.of() : List.copyOf(speakers);
        }
    }

    public record FusedInfo(
            long chunkId,
            long corpusId,
            int chunkIndex,
            String text,
            List<String> speakers,
            double fusionScore,
            int denseRank,
            int keywordRank,
            int coarseRank) {
        public FusedInfo {
            speakers = speakers == null ? List.of() : List.copyOf(speakers);
        }
    }

    public record RerankInfo(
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
        public RerankInfo {
            speakers = speakers == null ? List.of() : List.copyOf(speakers);
        }
    }

    public record ContextInfo(
            int citationIndex,
            long chunkId,
            long corpusId,
            int chunkIndex,
            String text,
            List<String> speakers,
            double vectorScore,
            double rerankScore) {
        public ContextInfo {
            speakers = speakers == null ? List.of() : List.copyOf(speakers);
        }
    }

    public record PromptInfo(
            String systemPrompt,
            String userPrompt,
            String contextText,
            int contextTokens,
            int citationCount) {
    }

    public record GenerationInfo(
            String model,
            int promptTokens,
            int completionTokens,
            int totalTokens,
            long latencyMs,
            boolean answered) {
    }
}

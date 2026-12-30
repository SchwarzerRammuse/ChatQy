package com.chatqy.generation;

/** 一次回答生成使用的检索/rerank/上下文参数快照。 */
public record GenerationParams(
        int candidateTopK,
        double similarityThreshold,
        int rerankTopN,
        double rerankMinScore,
        int contextMaxTokens,
        int contextMaxChunks) {

    public GenerationParams {
        if (candidateTopK <= 0 || rerankTopN <= 0) {
            throw new IllegalArgumentException("candidateTopK 和 rerankTopN 必须大于 0");
        }
        if (rerankTopN > candidateTopK) {
            throw new IllegalArgumentException("rerankTopN 不能大于 candidateTopK");
        }
        if (Double.isNaN(similarityThreshold) || similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalArgumentException("similarityThreshold 必须在 [0, 1] 范围内");
        }
        if (Double.isNaN(rerankMinScore) || rerankMinScore < 0 || rerankMinScore > 1) {
            throw new IllegalArgumentException("rerankMinScore 必须在 [0, 1] 范围内");
        }
        if (contextMaxTokens <= 0 || contextMaxChunks <= 0) {
            throw new IllegalArgumentException("context 预算参数必须大于 0");
        }
    }

    /** 兼容旧调用：不启用 rerank 最低分过滤。 */
    public GenerationParams(
            int candidateTopK,
            double similarityThreshold,
            int rerankTopN,
            int contextMaxTokens,
            int contextMaxChunks) {
        this(candidateTopK, similarityThreshold, rerankTopN, 0.0, contextMaxTokens, contextMaxChunks);
    }

    public ContextOptions toContextOptions() {
        return new ContextOptions(contextMaxTokens, contextMaxChunks);
    }
}
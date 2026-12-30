package com.chatqy.runtime;

import com.chatqy.generation.GenerationParams;
import com.chatqy.generation.ContextOptions;

/** 合并 global 与 conversation 覆盖后的有效运行参数。 */
public record EffectiveParams(
        int candidateTopK,
        double similarityThreshold,
        int rerankTopN,
        double rerankMinScore,
        int contextMaxTokens,
        int contextMaxChunks,
        long userMaxTokens,
        long conversationMaxTokens) {

    public EffectiveParams {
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
        if (userMaxTokens < 0 || conversationMaxTokens < 0) {
            throw new IllegalArgumentException("token 配额不能小于 0");
        }
    }

    public static EffectiveParams defaults() {
        return new EffectiveParams(30, 0.0, 5, 0.2, 2000, 5, 0, 0);
    }

    public GenerationParams toGenerationParams() {
        return new GenerationParams(
                candidateTopK,
                similarityThreshold,
                rerankTopN,
                rerankMinScore,
                contextMaxTokens,
                contextMaxChunks);
    }

    public ContextOptions toContextOptions() {
        return new ContextOptions(contextMaxTokens, contextMaxChunks);
    }
}
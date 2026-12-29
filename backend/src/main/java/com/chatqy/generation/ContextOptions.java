package com.chatqy.generation;

/** 组装 LLM 上下文时的预算配置。 */
public record ContextOptions(int maxTokens, int maxChunks) {

    public ContextOptions {
        if (maxTokens <= 0) {
            throw new IllegalArgumentException("maxTokens 必须大于 0");
        }
        if (maxChunks <= 0) {
            throw new IllegalArgumentException("maxChunks 必须大于 0");
        }
    }
}
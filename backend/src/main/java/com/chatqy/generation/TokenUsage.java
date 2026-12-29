package com.chatqy.generation;

/** 单次回答的 token 用量。 */
public record TokenUsage(int promptTokens, int completionTokens, int totalTokens) {

    public static final TokenUsage ZERO = new TokenUsage(0, 0, 0);

    public TokenUsage {
        if (promptTokens < 0 || completionTokens < 0 || totalTokens < 0) {
            throw new IllegalArgumentException("token 用量不能为负数");
        }
    }

    public static TokenUsage from(Integer promptTokens, Integer completionTokens, Integer totalTokens) {
        int prompt = nonNegative(promptTokens);
        int completion = nonNegative(completionTokens);
        int total = totalTokens == null ? prompt + completion : nonNegative(totalTokens);
        return new TokenUsage(prompt, completion, total);
    }

    private static int nonNegative(Integer value) {
        return value == null ? 0 : Math.max(0, value);
    }
}
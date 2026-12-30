package com.chatqy.manage;

/** 按天 token 用量。 */
public record TokenByDay(
        String day,
        long messages,
        long promptTokens,
        long completionTokens,
        long totalTokens) {
}
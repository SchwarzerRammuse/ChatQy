package com.chatqy.manage;

/** 管理端概览统计。 */
public record AnalyticsOverview(
        long userCount,
        long enabledUserCount,
        long corpusCount,
        long readyCorpusCount,
        long chunkCount,
        long indexedChunkCount,
        long conversationCount,
        long messageCount,
        long promptTokens,
        long completionTokens,
        long totalTokens,
        long evaluationQuestionCount,
        long evaluationRunCount) {
}
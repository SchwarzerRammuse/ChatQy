package com.chatqy.generation;

import java.util.List;

/** 一次 RAG 回答：回答文本、引用、token 用量、模型与耗时。 */
public record ChatAnswer(
        String answer,
        List<Citation> citations,
        TokenUsage usage,
        String model,
        long latencyMs,
        boolean answered) {

    public ChatAnswer {
        answer = answer == null ? "" : answer;
        citations = citations == null ? List.of() : List.copyOf(citations);
        usage = usage == null ? TokenUsage.ZERO : usage;
        model = model == null ? "unknown" : model;
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs 不能小于 0");
        }
    }
}
package com.chatqy.generation;

import java.util.List;

import com.chatqy.debug.DebugTrace;

/** 一次 RAG 回答：回答文本、引用、token 用量、模型、耗时与可选调试链路。 */
public record ChatAnswer(
        String answer,
        List<Citation> citations,
        TokenUsage usage,
        String model,
        long latencyMs,
        boolean answered,
        DebugTrace debugTrace) {

    /** 兼容旧调用/测试：不带调试链路。 */
    public ChatAnswer(
            String answer,
            List<Citation> citations,
            TokenUsage usage,
            String model,
            long latencyMs,
            boolean answered) {
        this(answer, citations, usage, model, latencyMs, answered, null);
    }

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

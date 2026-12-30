package com.chatqy.debug;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class DebugTraceJsonTest {

    @Test
    void shouldRoundTripDebugTraceJson() {
        DebugTrace trace = new DebugTrace(
                new DebugTrace.RequestInfo(
                        "周末去哪喝茶？", "张三",
                        List.of(new DebugTrace.ScopeInfo(7L, "张三")),
                        2, 30, 0.0, 30, 60, 5, 0.2, 1000, 5),
                new DebugTrace.RetrievalInfo(
                        List.of(new DebugTrace.ChunkInfo(
                                101, 7, 1, "切片A", List.of("张三"), 0.72)),
                        List.of(new DebugTrace.ChunkInfo(
                                102, 7, 2, "切片B", List.of("李四"), 3.5)),
                        true,
                        "全文索引缺失",
                        List.of(new DebugTrace.FusedInfo(
                                101, 7, 1, "切片A", List.of("张三"), 0.016, 1, 0, 1)),
                        List.of(new DebugTrace.RerankInfo(
                                101, 7, 1, "切片A", List.of("张三"), 0.95, 1, 1, true, null),
                                new DebugTrace.RerankInfo(
                                        102, 7, 2, "切片B", List.of("李四"), 0.10, 2, 2, false, "低于 rerank.minScore")),
                        List.of(new DebugTrace.RerankInfo(
                                101, 7, 1, "切片A", List.of("张三"), 0.95, 1, 1, true, null)),
                        List.of(new DebugTrace.ContextInfo(
                                1, 101, 7, 1, "切片A", List.of("张三"), 0.72, 0.95)),
                        null,
                        12),
                new DebugTrace.PromptInfo("system prompt", "user prompt", "context", 120, 1),
                new DebugTrace.GenerationInfo("deepseek-chat", 120, 25, 145, 1500, true));

        String json = JsonMapper.shared().writeValueAsString(trace);
        DebugTrace restored = JsonMapper.shared().readValue(json, DebugTrace.class);

        assertThat(restored).isEqualTo(trace);
    }
}

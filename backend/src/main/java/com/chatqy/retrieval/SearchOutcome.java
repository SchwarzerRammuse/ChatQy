package com.chatqy.retrieval;

import java.util.List;

/** 混合检索结果 + 调试链路。 */
public record SearchOutcome(List<RerankedChunk> chunks, SearchTrace trace) {

    public SearchOutcome {
        chunks = chunks == null ? List.of() : List.copyOf(chunks);
        if (trace == null) {
            throw new IllegalArgumentException("trace 不能为空");
        }
    }
}

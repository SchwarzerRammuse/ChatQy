package com.chatqy.rerank;

/** 检索流水线的 rerank 参数：先粗召回 candidateTopK 条，再精排取 topN 条。 */
public record RerankOptions(int candidateTopK, int topN) {

    public RerankOptions {
        if (candidateTopK <= 0) {
            throw new IllegalArgumentException("candidateTopK 必须大于 0");
        }
        if (topN <= 0) {
            throw new IllegalArgumentException("topN 必须大于 0");
        }
        if (topN > candidateTopK) {
            throw new IllegalArgumentException("topN 不能大于 candidateTopK");
        }
    }
}
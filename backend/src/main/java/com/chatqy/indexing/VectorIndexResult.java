package com.chatqy.indexing;

/** 一次向量化执行的结果。 */
public record VectorIndexResult(long corpusId, int indexedCount) {
}
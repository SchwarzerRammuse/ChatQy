package com.chatqy.manage;

/** 某语料下切片向量化状态统计。 */
public record ChunkStatusCounts(long total, long pending, long indexed, long failed) {
}
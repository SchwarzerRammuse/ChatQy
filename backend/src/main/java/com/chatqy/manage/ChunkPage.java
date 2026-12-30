package com.chatqy.manage;

import java.util.List;

/** 切片分页结果。 */
public record ChunkPage(List<ChunkSummary> items, long total, int page, int size) {
}
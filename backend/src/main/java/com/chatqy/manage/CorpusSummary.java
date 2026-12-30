package com.chatqy.manage;

import java.time.LocalDateTime;

/** 管理端/目录接口使用的语料摘要（包含切片与向量化状态统计）。 */
public record CorpusSummary(
        long id,
        String name,
        String platform,
        String chatType,
        String externalConversationId,
        String relativePath,
        String fileHash,
        long fileSize,
        int declaredMessageCount,
        int parsedMessageCount,
        int chunkCount,
        String status,
        String errorMessage,
        Long createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        ChunkStatusCounts chunkStats) {
}
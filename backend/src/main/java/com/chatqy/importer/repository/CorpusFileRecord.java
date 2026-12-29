package com.chatqy.importer.repository;

import java.time.LocalDateTime;

/** 对应 corpus_file 表的一行（不含数据库自增 id）。 */
public record CorpusFileRecord(
        String name,
        String platform,
        String chatType,
        String externalConversationId,
        String relativePath,
        String fileHash,
        long fileSize,
        LocalDateTime exportedAt,
        int declaredMessageCount,
        int parsedMessageCount,
        int chunkCount,
        String selfSender,
        String status,
        Long createdBy) {
}
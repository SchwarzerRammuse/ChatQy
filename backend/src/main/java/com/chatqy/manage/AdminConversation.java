package com.chatqy.manage;

import java.time.LocalDateTime;

/** 管理端查看的全量会话摘要。 */
public record AdminConversation(
        long id,
        long userId,
        String username,
        long corpusId,
        String corpusName,
        String personaSender,
        String title,
        long messageCount,
        long totalTokens,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
package com.chatqy.conversation;

import java.time.LocalDateTime;

/** MySQL 中 conversation 表的一行。 */
public record ConversationRecord(
        long id,
        long userId,
        long corpusId,
        String personaSender,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
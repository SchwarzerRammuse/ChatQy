package com.chatqy.conversation;

import java.time.LocalDateTime;

/** MySQL 中 conversation 表的一行。personaMemberId 为空表示通用问答，personaSender 是人设名称快照。 */
public record ConversationRecord(
        long id,
        long userId,
        Long personaMemberId,
        String personaSender,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
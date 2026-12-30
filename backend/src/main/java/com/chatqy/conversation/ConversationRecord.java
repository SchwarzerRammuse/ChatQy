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
        LocalDateTime updatedAt,
        boolean debugEnabled) {

    /** 兼容旧调用/测试：默认关闭调试模式。 */
    public ConversationRecord(
            long id,
            long userId,
            Long personaMemberId,
            String personaSender,
            String title,
            LocalDateTime createdAt,
            LocalDateTime updatedAt) {
        this(id, userId, personaMemberId, personaSender, title, createdAt, updatedAt, false);
    }
}

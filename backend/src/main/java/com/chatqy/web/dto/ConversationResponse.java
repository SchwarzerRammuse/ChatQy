package com.chatqy.web.dto;

import java.time.LocalDateTime;

import com.chatqy.conversation.ConversationRecord;

/** 会话列表/详情响应。 */
public record ConversationResponse(
        long id,
        long userId,
        Long personaMemberId,
        String personaSender,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean debugEnabled) {

    public static ConversationResponse from(ConversationRecord record) {
        return new ConversationResponse(
                record.id(),
                record.userId(),
                record.personaMemberId(),
                record.personaSender(),
                record.title(),
                record.createdAt(),
                record.updatedAt(),
                record.debugEnabled());
    }
}

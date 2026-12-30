package com.chatqy.web.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.chatqy.conversation.ChatMessageRecord;
import com.chatqy.generation.Citation;
import com.chatqy.generation.TokenUsage;

/** 单条聊天记录响应。 */
public record ChatMessageResponse(
        long id,
        String role,
        String content,
        List<Citation> citations,
        TokenUsage usage,
        String model,
        Integer latencyMs,
        LocalDateTime createdAt) {

    public static ChatMessageResponse from(ChatMessageRecord record) {
        return new ChatMessageResponse(
                record.id(),
                record.role(),
                record.content(),
                record.citations(),
                record.usage(),
                record.model(),
                record.latencyMs(),
                record.createdAt());
    }
}
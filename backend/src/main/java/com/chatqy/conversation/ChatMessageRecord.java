package com.chatqy.conversation;

import java.time.LocalDateTime;
import java.util.List;

import com.chatqy.debug.DebugTrace;
import com.chatqy.generation.Citation;
import com.chatqy.generation.TokenUsage;

/** MySQL 中 chat_message 表的一行，引用/调试链路在数据库里以 JSON 保存。 */
public record ChatMessageRecord(
        long id,
        long conversationId,
        String role,
        String content,
        List<Citation> citations,
        TokenUsage usage,
        String model,
        Integer latencyMs,
        LocalDateTime createdAt,
        DebugTrace debugTrace) {

    /** 兼容旧调用/测试：不带调试链路。 */
    public ChatMessageRecord(
            long id,
            long conversationId,
            String role,
            String content,
            List<Citation> citations,
            TokenUsage usage,
            String model,
            Integer latencyMs,
            LocalDateTime createdAt) {
        this(id, conversationId, role, content, citations, usage, model, latencyMs, createdAt, null);
    }

    public ChatMessageRecord {
        citations = citations == null ? List.of() : List.copyOf(citations);
        usage = usage == null ? TokenUsage.ZERO : usage;
    }
}

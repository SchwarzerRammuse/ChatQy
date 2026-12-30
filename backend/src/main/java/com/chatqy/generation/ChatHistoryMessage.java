package com.chatqy.generation;

/** 送入大模型提示词的短期历史消息（只包含 user / assistant）。 */
public record ChatHistoryMessage(String role, String content) {

    public ChatHistoryMessage {
        if (!"user".equals(role) && !"assistant".equals(role)) {
            throw new IllegalArgumentException("历史消息 role 只能是 user 或 assistant");
        }
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("历史消息 content 不能为空");
        }
        content = content.trim();
    }
}
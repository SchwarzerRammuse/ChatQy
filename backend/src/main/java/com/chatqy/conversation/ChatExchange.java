package com.chatqy.conversation;

import com.chatqy.generation.ChatAnswer;

/** 一轮问答落库后的结果。 */
public record ChatExchange(
        long conversationId,
        long userMessageId,
        long assistantMessageId,
        ChatAnswer answer) {

    public ChatExchange {
        if (conversationId <= 0 || userMessageId <= 0 || assistantMessageId <= 0) {
            throw new IllegalArgumentException("会话和消息 id 必须大于 0");
        }
        if (answer == null) {
            throw new IllegalArgumentException("answer 不能为空");
        }
    }
}
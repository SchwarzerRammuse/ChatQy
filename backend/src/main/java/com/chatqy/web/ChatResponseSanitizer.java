package com.chatqy.web;

import java.util.List;
import java.util.regex.Pattern;

import com.chatqy.conversation.ChatExchange;
import com.chatqy.generation.ChatAnswer;
import com.chatqy.web.dto.ChatMessageResponse;

/**
 * 普通用户聊天响应脱敏：不返回引用列表（命中的切片原文、发言人、时间、语料 ID、检索分数），
 * 同时去掉回答正文中的 [1]、[2] 引用标记，避免暴露检索命中了哪些资料。管理员保留引用用于核对。
 */
public final class ChatResponseSanitizer {

    private static final Pattern CITATION_MARKER = Pattern.compile("[ \\t]*\\[\\d+]");

    private ChatResponseSanitizer() {
    }

    public static String stripCitationMarkers(String text) {
        if (text == null) {
            return "";
        }
        return CITATION_MARKER.matcher(text).replaceAll("");
    }

    public static ChatAnswer sanitize(ChatAnswer answer, boolean admin) {
        if (answer == null || admin) {
            return answer;
        }
        return new ChatAnswer(
                stripCitationMarkers(answer.answer()),
                List.of(),
                answer.usage(),
                answer.model(),
                answer.latencyMs(),
                answer.answered(),
                null);
    }

    public static ChatExchange sanitize(ChatExchange exchange, boolean admin) {
        if (exchange == null || admin) {
            return exchange;
        }
        return new ChatExchange(
                exchange.conversationId(),
                exchange.userMessageId(),
                exchange.assistantMessageId(),
                sanitize(exchange.answer(), false));
    }

    public static ChatMessageResponse sanitize(ChatMessageResponse message, boolean admin) {
        if (message == null || admin) {
            return message;
        }
        String content = "assistant".equals(message.role())
                ? stripCitationMarkers(message.content())
                : message.content();
        return new ChatMessageResponse(
                message.id(),
                message.role(),
                content,
                List.of(),
                message.usage(),
                message.model(),
                message.latencyMs(),
                message.createdAt(),
                null);
    }
}
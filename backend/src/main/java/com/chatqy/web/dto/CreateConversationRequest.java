package com.chatqy.web.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 创建会话请求。 */
public record CreateConversationRequest(
        @Positive long userId,
        @Positive long corpusId,
        @Size(max = 128) String personaSender,
        @Size(max = 128) String title) {
}
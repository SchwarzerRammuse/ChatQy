package com.chatqy.web.dto;

import jakarta.validation.constraints.NotBlank;

/** 发送聊天消息请求。 */
public record SendMessageRequest(@NotBlank String question) {
}
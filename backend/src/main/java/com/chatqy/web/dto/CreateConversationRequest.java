package com.chatqy.web.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** 创建会话请求；userId 取自登录态。personaMemberId 为空表示通用问答（不指定模拟群友）。 */
public record CreateConversationRequest(
        @Positive Long personaMemberId,
        @Size(max = 128) String title) {
}
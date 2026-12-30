package com.chatqy.manage;

/** 按用户汇总的会话与 token 用量。 */
public record TokenByUser(
        long userId,
        String username,
        long conversations,
        long messages,
        long promptTokens,
        long completionTokens,
        long totalTokens) {
}
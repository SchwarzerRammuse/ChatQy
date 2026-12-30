package com.chatqy.manage;

/** 按模型汇总的 token 用量。 */
public record TokenByModel(String model, long messages, long promptTokens, long completionTokens, long totalTokens) {
}
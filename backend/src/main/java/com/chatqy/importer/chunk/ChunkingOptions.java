package com.chatqy.importer.chunk;

/**
 * 群聊切片参数。
 *
 * @param sessionGapMinutes 相邻消息超过多少分钟切新会话
 * @param targetTokens 期望的切片 token 目标（达到后，下一条消息触发换片）
 * @param maxTokens 单个切片硬上限
 * @param overlapMessages 相邻切片最多重叠的消息条数
 * @param overlapTokens 相邻切片重叠消息的 token 预算
 * @param quoteMaxTokens 引用原文的最大 token 数，超出截断
 */
public record ChunkingOptions(
        int sessionGapMinutes,
        int targetTokens,
        int maxTokens,
        int overlapMessages,
        int overlapTokens,
        int quoteMaxTokens) {

    public ChunkingOptions {
        if (sessionGapMinutes <= 0) {
            throw new IllegalArgumentException("sessionGapMinutes 必须大于 0");
        }
        if (targetTokens <= 0 || maxTokens <= 0 || targetTokens > maxTokens) {
            throw new IllegalArgumentException("必须满足 0 < targetTokens <= maxTokens");
        }
        if (overlapMessages < 0 || overlapTokens < 0 || overlapTokens >= maxTokens) {
            throw new IllegalArgumentException("必须满足 overlapMessages >= 0 且 0 <= overlapTokens < maxTokens");
        }
        if (quoteMaxTokens <= 0) {
            throw new IllegalArgumentException("quoteMaxTokens 必须大于 0");
        }
    }

    public static ChunkingOptions defaults() {
        return new ChunkingOptions(30, 300, 450, 2, 60, 60);
    }
}
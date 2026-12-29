package com.chatqy.importer.chunk;

import java.util.List;

/**
 * 文本 token 计数与切分抽象。
 *
 * <p>切片预算是按 token 算的，不同模型的 tokenizer 结果不同；
 * 把计数逻辑抽象出来，后面换 embedding/LLM 模型时只替换实现。</p>
 */
public interface TokenCounter {

    int count(String text);

    /**
     * 截断到不超过 maxTokens，截断时追加省略号。
     */
    String truncate(String text, int maxTokens);

    /**
     * 按 token 窗口切分长文本，相邻窗口保留约 overlapTokens 的重叠。
     */
    List<String> split(String text, int maxTokens, int overlapTokens);
}
package com.chatqy.importer.markdown;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 消息正文中的引用块。
 *
 * <p>导出文件里有三种引用头：
 * 1. 引用 昵称（HH:MM）
 * 2. 引用 昵称（YYYY-MM-DD HH:MM）
 * 3. 引用 昵称（没有时间）
 * 所以 date/time 都可能为 null。</p>
 */
public record QuoteBlock(String sender, LocalDate date, LocalTime time, String text) {
}
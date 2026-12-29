package com.chatqy.importer.repository;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** 对应 corpus_message 表的一行（不含数据库自增 id 和 corpus_id）。 */
public record CorpusMessageRecord(
        int seq,
        LocalDateTime messageTime,
        String sender,
        String contentRaw,
        String contentText,
        String msgType,
        boolean placeholder,
        String quoteSender,
        LocalTime quoteTime,
        String quoteText,
        String msgHash) {
}
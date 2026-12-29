package com.chatqy.importer.markdown;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/**
 * 解析出来的一条顶层消息。
 *
 * <p>contentRaw 保留原始正文（含引用块和系统事件行）；
 * contentText 是剥离引用块、系统事件后的正文，供后续切片和展示使用。</p>
 */
public record ChatMessage(
        int seq,
        LocalDate date,
        LocalTime time,
        LocalDateTime messageTime,
        String speaker,
        String contentRaw,
        String contentText,
        QuoteBlock quote,
        List<SystemEvent> systemEvents,
        MessageType type,
        boolean placeholder,
        boolean incomplete,
        int lineNumber) {

    public ChatMessage {
        systemEvents = systemEvents == null ? List.of() : List.copyOf(systemEvents);
    }
}
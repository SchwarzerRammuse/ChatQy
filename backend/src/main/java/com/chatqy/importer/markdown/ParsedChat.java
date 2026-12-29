package com.chatqy.importer.markdown;

import java.util.List;

/**
 * 一份导出 Markdown 的解析结果。
 */
public record ParsedChat(
        ChatExportMeta meta,
        List<ChatMessage> messages,
        List<String> warnings) {

    public ParsedChat {
        messages = List.copyOf(messages);
        warnings = List.copyOf(warnings);
    }

    public long systemEventCount() {
        return messages.stream().mapToLong(m -> m.systemEvents().size()).sum();
    }

    public long incompleteCount() {
        return messages.stream().filter(ChatMessage::incomplete).count();
    }

    public long placeholderCount() {
        return messages.stream().filter(ChatMessage::placeholder).count();
    }
}
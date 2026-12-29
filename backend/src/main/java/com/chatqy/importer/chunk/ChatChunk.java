package com.chatqy.importer.chunk;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 切片结果。index 从 1 开始，messageSeqs 对应解析结果的 ChatMessage.seq，
 * 后续入库时再映射为 corpus_message.id。
 */
public record ChatChunk(
        int index,
        String text,
        int tokenCount,
        LocalDateTime startTime,
        LocalDateTime endTime,
        List<String> speakers,
        List<Integer> messageSeqs,
        String contentHash) {

    public ChatChunk {
        speakers = speakers == null ? List.of() : List.copyOf(speakers);
        messageSeqs = messageSeqs == null ? List.of() : List.copyOf(messageSeqs);
    }
}
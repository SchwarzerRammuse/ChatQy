package com.chatqy.generation;

import java.time.LocalDateTime;
import java.util.List;

/** 返回给前端的引用信息，与回答中的 [编号] 对应。 */
public record Citation(
        int index,
        long chunkId,
        long corpusId,
        int chunkIndex,
        String text,
        List<String> speakers,
        LocalDateTime startTime,
        LocalDateTime endTime,
        double vectorScore,
        double rerankScore) {

    public Citation {
        if (index <= 0) {
            throw new IllegalArgumentException("citation index 必须从 1 开始");
        }
        if (text == null) {
            text = "";
        }
        speakers = speakers == null ? List.of() : List.copyOf(speakers);
    }
}
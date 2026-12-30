package com.chatqy.evaluation;

import java.util.List;

/** 评测时保存的检索排名快照。 */
public record RetrievedSnapshot(
        int rank,
        long chunkId,
        int chunkIndex,
        List<String> speakers,
        double vectorScore,
        double rerankScore,
        String textPreview) {
}
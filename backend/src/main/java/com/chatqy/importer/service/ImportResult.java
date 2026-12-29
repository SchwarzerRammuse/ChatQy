package com.chatqy.importer.service;

import java.util.List;

/** 单次语料导入结果。 */
public record ImportResult(
        long corpusId,
        String relativePath,
        String fileHash,
        int parsedMessageCount,
        int chunkCount,
        List<String> warnings) {

    public ImportResult {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
}
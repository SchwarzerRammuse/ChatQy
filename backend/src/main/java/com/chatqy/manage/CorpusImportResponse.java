package com.chatqy.manage;

import com.chatqy.importer.service.ImportResult;

/** 上传并导入后的响应。 */
public record CorpusImportResponse(ImportResult result, CorpusSummary corpus) {
}
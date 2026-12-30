package com.chatqy.manage;

/** chat 端可选择的语料摘要。 */
public record CatalogCorpus(long id, String name, String platform, String chatType, int chunkCount) {
}
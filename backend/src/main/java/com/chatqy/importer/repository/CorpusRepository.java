package com.chatqy.importer.repository;

import java.util.Map;
import java.util.List;

/** 语料导入涉及的 MySQL 持久化操作。 */
public interface CorpusRepository {

    long insertCorpusFile(CorpusFileRecord record);

    void insertMessages(long corpusId, List<CorpusMessageRecord> messages);

    /** 查询某个语料下 seq -> corpus_message.id 的映射，用于填充 chunk.message_ids。 */
    Map<Integer, Long> findMessageIdsBySeq(long corpusId);

    void insertChunks(long corpusId, List<ChunkRecord> chunks);

    void updateCorpusStatus(long corpusId, String status, int chunkCount, String errorMessage);
}
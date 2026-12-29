package com.chatqy.indexing;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 由 chunk.id 生成确定性的 Qdrant point id。
 *
 * <p>Spring AI 的 QdrantVectorStore 内部使用 UUID.fromString(document.getId())，
 * 所以 Qdrant point id 必须是 UUID，不能直接用数字 id。使用名称 UUID（v3）的好处：
 * 同一个 chunk 重试向量化时得到相同 point id，Qdrant upsert 会覆盖而不是产生重复点。</p>
 */
public final class ChunkPointIds {

    private static final String PREFIX = "chatqy-chunk:";

    private ChunkPointIds() {
    }

    public static String forChunk(long chunkId) {
        return UUID.nameUUIDFromBytes((PREFIX + chunkId).getBytes(StandardCharsets.UTF_8)).toString();
    }
}
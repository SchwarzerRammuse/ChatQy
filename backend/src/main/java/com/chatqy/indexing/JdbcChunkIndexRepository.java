package com.chatqy.indexing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

/** MySQL 版切片向量化状态 Repository。 */
@Repository
public class JdbcChunkIndexRepository implements ChunkIndexRepository {

    private static final String SELECT_PENDING_SQL = """
            SELECT id, corpus_id, chunk_index, text, token_count, start_time, end_time,
                   speakers, qdrant_point_id, embedding_status
            FROM chunk
            WHERE corpus_id = ? AND embedding_status = 'pending'
            ORDER BY chunk_index
            LIMIT ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcChunkIndexRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ChunkIndexRecord> findPendingChunks(long corpusId, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit 必须大于 0");
        }
        return jdbcTemplate.query(
                SELECT_PENDING_SQL,
                (rs, rowNum) -> mapRow(rs),
                corpusId,
                limit);
    }

    @Override
    public void markIndexed(long chunkId, String qdrantPointId) {
        int updated = jdbcTemplate.update(
                "UPDATE chunk SET embedding_status = 'indexed', qdrant_point_id = ? WHERE id = ?",
                qdrantPointId,
                chunkId);
        if (updated != 1) {
            throw new IllegalStateException("标记切片 indexed 失败，chunkId=" + chunkId + "，updated=" + updated);
        }
    }

    @Override
    public void markFailed(long chunkId) {
        jdbcTemplate.update(
                "UPDATE chunk SET embedding_status = 'failed' WHERE id = ?",
                chunkId);
    }

    @Override
    public int resetFailedToPending(long corpusId) {
        return jdbcTemplate.update(
                "UPDATE chunk SET embedding_status = 'pending' WHERE corpus_id = ? AND embedding_status = 'failed'",
                corpusId);
    }

    private ChunkIndexRecord mapRow(ResultSet rs) throws SQLException {
        long id = rs.getLong("id");
        long corpusId = rs.getLong("corpus_id");
        int chunkIndex = rs.getInt("chunk_index");
        String text = rs.getString("text");
        int tokenCount = rs.getInt("token_count");
        LocalDateTime startTime = rs.getObject("start_time", LocalDateTime.class);
        LocalDateTime endTime = rs.getObject("end_time", LocalDateTime.class);
        List<String> speakers = parseSpeakers(rs.getString("speakers"));
        String qdrantPointId = rs.getString("qdrant_point_id");
        String embeddingStatus = rs.getString("embedding_status");
        return new ChunkIndexRecord(
                id, corpusId, chunkIndex, text, tokenCount,
                startTime, endTime, speakers, qdrantPointId, embeddingStatus);
    }

    private static List<String> parseSpeakers(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            String[] values = JsonMapper.shared().readValue(json, String[].class);
            return values == null ? List.of() : List.of(values);
        } catch (Exception ex) {
            throw new IllegalStateException("解析 chunk.speakers JSON 失败: " + json, ex);
        }
    }
}
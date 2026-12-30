package com.chatqy.manage;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

/** 管理端语料/切片/群友查询，直接读 MySQL。 */
@Repository
public class ManageRepository {

    private static final String CORPUS_SELECT = """
            SELECT c.id, c.name, c.platform, c.chat_type, c.external_conversation_id,
                   c.relative_path, c.file_hash, c.file_size, c.declared_message_count,
                   c.parsed_message_count, c.chunk_count, c.status, c.error_message,
                   c.created_by, c.created_at, c.updated_at,
                   COALESCE(k.total_count, 0) AS stat_total,
                   COALESCE(k.pending_count, 0) AS stat_pending,
                   COALESCE(k.indexed_count, 0) AS stat_indexed,
                   COALESCE(k.failed_count, 0) AS stat_failed
            FROM corpus_file c
            LEFT JOIN (
                SELECT corpus_id,
                       COUNT(*) AS total_count,
                       SUM(CASE WHEN embedding_status = 'pending' THEN 1 ELSE 0 END) AS pending_count,
                       SUM(CASE WHEN embedding_status = 'indexed' THEN 1 ELSE 0 END) AS indexed_count,
                       SUM(CASE WHEN embedding_status = 'failed' THEN 1 ELSE 0 END) AS failed_count
                FROM chunk
                GROUP BY corpus_id
            ) k ON k.corpus_id = c.id
            """;

    private final JdbcTemplate jdbcTemplate;

    public ManageRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<CorpusSummary> listCorpora() {
        return jdbcTemplate.query(
                CORPUS_SELECT + " ORDER BY c.id DESC",
                (rs, rowNum) -> mapCorpus(rs));
    }

    public Optional<CorpusSummary> findCorpus(long corpusId) {
        List<CorpusSummary> rows = jdbcTemplate.query(
                CORPUS_SELECT + " WHERE c.id = ?",
                (rs, rowNum) -> mapCorpus(rs),
                corpusId);
        return rows.stream().findFirst();
    }

    public boolean corpusExists(long corpusId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM corpus_file WHERE id = ?", Long.class, corpusId);
        return count != null && count > 0;
    }

    public void deleteCorpusRow(long corpusId) {
        jdbcTemplate.update("DELETE FROM corpus_file WHERE id = ?", corpusId);
    }

    public ChunkStatusCounts chunkStatusCounts(long corpusId) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*) AS total_count,
                       COALESCE(SUM(CASE WHEN embedding_status = 'pending' THEN 1 ELSE 0 END), 0) AS pending_count,
                       COALESCE(SUM(CASE WHEN embedding_status = 'indexed' THEN 1 ELSE 0 END), 0) AS indexed_count,
                       COALESCE(SUM(CASE WHEN embedding_status = 'failed' THEN 1 ELSE 0 END), 0) AS failed_count
                FROM chunk WHERE corpus_id = ?
                """, (rs, rowNum) -> new ChunkStatusCounts(
                rs.getLong("total_count"),
                rs.getLong("pending_count"),
                rs.getLong("indexed_count"),
                rs.getLong("failed_count")), corpusId);
    }

    public ChunkPage listChunks(long corpusId, String status, String keyword, int page, int size) {
        StringBuilder where = new StringBuilder(" WHERE corpus_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(corpusId);
        if (status != null && !status.isBlank()) {
            where.append(" AND embedding_status = ?");
            params.add(status.trim());
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" AND text LIKE ?");
            params.add("%" + keyword.trim() + "%");
        }

        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chunk" + where, Long.class, params.toArray());
        int safePage = Math.max(page, 1);
        int safeSize = Math.max(1, Math.min(size, 100));
        long offset = (long) (safePage - 1) * safeSize;
        List<Object> queryParams = new ArrayList<>(params);
        queryParams.add(safeSize);
        queryParams.add(offset);
        List<ChunkSummary> items = jdbcTemplate.query(
                "SELECT id, corpus_id, chunk_index, text, token_count, speakers, start_time, end_time, "
                        + "embedding_status, qdrant_point_id FROM chunk" + where
                        + " ORDER BY chunk_index, id LIMIT ? OFFSET ?",
                (rs, rowNum) -> mapChunk(rs),
                queryParams.toArray());
        return new ChunkPage(items, total == null ? 0 : total, safePage, safeSize);
    }

    public List<SpeakerCount> listSpeakers(long corpusId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return jdbcTemplate.query("""
                SELECT sender, COUNT(*) AS message_count
                FROM corpus_message
                WHERE corpus_id = ? AND sender IS NOT NULL AND TRIM(sender) <> ''
                GROUP BY sender
                ORDER BY message_count DESC, sender
                LIMIT ?
                """, (rs, rowNum) -> new SpeakerCount(
                rs.getString("sender"), rs.getLong("message_count")),
                corpusId, safeLimit);
    }

    /** 检查给定 chunkId 是否全部存在（全库范围，用于评测期望切片）。 */
    public boolean chunksExist(List<Long> chunkIds) {
        if (chunkIds == null || chunkIds.isEmpty()) {
            return true;
        }
        List<Long> distinct = chunkIds.stream().distinct().toList();
        String placeholders = String.join(",", distinct.stream().map(id -> "?").toList());
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chunk WHERE id IN (" + placeholders + ")",
                Long.class, distinct.toArray());
        return count != null && count == distinct.size();
    }

    /** 检查给定 chunkId 是否全部存在且都属于指定语料。 */
    public boolean chunksBelongToCorpus(long corpusId, List<Long> chunkIds) {
        if (chunkIds == null || chunkIds.isEmpty()) {
            return true;
        }
        List<Long> distinct = chunkIds.stream().distinct().toList();
        String placeholders = String.join(",", distinct.stream().map(id -> "?").toList());
        List<Object> params = new ArrayList<>();
        params.add(corpusId);
        params.addAll(distinct);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chunk WHERE corpus_id = ? AND id IN (" + placeholders + ")",
                Long.class, params.toArray());
        return count != null && count == distinct.size();
    }

    private static CorpusSummary mapCorpus(ResultSet rs) throws SQLException {
        return new CorpusSummary(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("platform"),
                rs.getString("chat_type"),
                rs.getString("external_conversation_id"),
                rs.getString("relative_path"),
                rs.getString("file_hash"),
                rs.getLong("file_size"),
                rs.getInt("declared_message_count"),
                rs.getInt("parsed_message_count"),
                rs.getInt("chunk_count"),
                rs.getString("status"),
                rs.getString("error_message"),
                rs.getObject("created_by") == null ? null : rs.getLong("created_by"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class),
                new ChunkStatusCounts(
                        rs.getLong("stat_total"),
                        rs.getLong("stat_pending"),
                        rs.getLong("stat_indexed"),
                        rs.getLong("stat_failed")));
    }

    private static ChunkSummary mapChunk(ResultSet rs) throws SQLException {
        return new ChunkSummary(
                rs.getLong("id"),
                rs.getLong("corpus_id"),
                rs.getInt("chunk_index"),
                rs.getString("text"),
                rs.getInt("token_count"),
                parseSpeakers(rs.getString("speakers")),
                rs.getObject("start_time", LocalDateTime.class),
                rs.getObject("end_time", LocalDateTime.class),
                rs.getString("embedding_status"),
                rs.getString("qdrant_point_id"));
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
package com.chatqy.manage;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 管理端数据分析查询。 */
@Repository
public class AnalyticsRepository {

    private final JdbcTemplate jdbcTemplate;

    public AnalyticsRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public AnalyticsOverview overview() {
        long userCount = queryLong("SELECT COUNT(*) FROM app_user");
        long enabledUsers = queryLong("SELECT COUNT(*) FROM app_user WHERE status = 1");
        long corpusCount = queryLong("SELECT COUNT(*) FROM corpus_file");
        long readyCorpusCount = queryLong("SELECT COUNT(*) FROM corpus_file WHERE status = 'ready'");
        long chunkCount = queryLong("SELECT COUNT(*) FROM chunk");
        long indexedChunkCount = queryLong("SELECT COUNT(*) FROM chunk WHERE embedding_status = 'indexed'");
        long conversationCount = queryLong("SELECT COUNT(*) FROM conversation");
        long messageCount = queryLong("SELECT COUNT(*) FROM chat_message");
        long promptTokens = queryLong("SELECT COALESCE(SUM(prompt_tokens), 0) FROM chat_message");
        long completionTokens = queryLong("SELECT COALESCE(SUM(completion_tokens), 0) FROM chat_message");
        long totalTokens = queryLong("SELECT COALESCE(SUM(total_tokens), 0) FROM chat_message");
        long evalQuestions = queryLong("SELECT COUNT(*) FROM evaluation_question");
        long evalRuns = queryLong("SELECT COUNT(*) FROM evaluation_run");
        return new AnalyticsOverview(
                userCount, enabledUsers, corpusCount, readyCorpusCount, chunkCount, indexedChunkCount,
                conversationCount, messageCount, promptTokens, completionTokens, totalTokens,
                evalQuestions, evalRuns);
    }

    public List<TokenByDay> tokenByDay(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 90));
        return jdbcTemplate.query("""
                SELECT DATE_FORMAT(created_at, '%Y-%m-%d') AS stat_day,
                       COUNT(*) AS messages,
                       COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                       COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                       COALESCE(SUM(total_tokens), 0) AS total_tokens
                FROM chat_message
                WHERE total_tokens > 0
                GROUP BY DATE_FORMAT(created_at, '%Y-%m-%d')
                ORDER BY stat_day DESC
                LIMIT ?
                """, (rs, rowNum) -> new TokenByDay(
                rs.getString("stat_day"),
                rs.getLong("messages"),
                rs.getLong("prompt_tokens"),
                rs.getLong("completion_tokens"),
                rs.getLong("total_tokens")), safeLimit);
    }

    public List<TokenByUser> tokenByUser() {
        return jdbcTemplate.query("""
                SELECT u.id AS user_id, u.username,
                       COUNT(DISTINCT c.id) AS conversations,
                       COUNT(m.id) AS messages,
                       COALESCE(SUM(m.prompt_tokens), 0) AS prompt_tokens,
                       COALESCE(SUM(m.completion_tokens), 0) AS completion_tokens,
                       COALESCE(SUM(m.total_tokens), 0) AS total_tokens
                FROM app_user u
                LEFT JOIN conversation c ON c.user_id = u.id
                LEFT JOIN chat_message m ON m.conversation_id = c.id
                GROUP BY u.id, u.username
                ORDER BY total_tokens DESC, u.id
                """, (rs, rowNum) -> new TokenByUser(
                rs.getLong("user_id"),
                rs.getString("username"),
                rs.getLong("conversations"),
                rs.getLong("messages"),
                rs.getLong("prompt_tokens"),
                rs.getLong("completion_tokens"),
                rs.getLong("total_tokens")));
    }

    public List<TokenByModel> tokenByModel() {
        return jdbcTemplate.query("""
                SELECT COALESCE(NULLIF(model, ''), 'unknown') AS model_name,
                       COUNT(*) AS messages,
                       COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                       COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                       COALESCE(SUM(total_tokens), 0) AS total_tokens
                FROM chat_message
                WHERE total_tokens > 0
                GROUP BY COALESCE(NULLIF(model, ''), 'unknown')
                ORDER BY total_tokens DESC
                """, (rs, rowNum) -> new TokenByModel(
                rs.getString("model_name"),
                rs.getLong("messages"),
                rs.getLong("prompt_tokens"),
                rs.getLong("completion_tokens"),
                rs.getLong("total_tokens")));
    }

    public List<AdminConversation> listConversations(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        return jdbcTemplate.query("""
                SELECT c.id, c.user_id, u.username, c.corpus_id, f.name AS corpus_name,
                       c.persona_sender, c.title, c.created_at, c.updated_at,
                       COALESCE(s.message_count, 0) AS message_count,
                       COALESCE(s.total_tokens, 0) AS total_tokens
                FROM conversation c
                JOIN app_user u ON u.id = c.user_id
                JOIN corpus_file f ON f.id = c.corpus_id
                LEFT JOIN (
                    SELECT conversation_id, COUNT(*) AS message_count,
                           COALESCE(SUM(total_tokens), 0) AS total_tokens
                    FROM chat_message GROUP BY conversation_id
                ) s ON s.conversation_id = c.id
                ORDER BY c.updated_at DESC, c.id DESC
                LIMIT ?
                """, (rs, rowNum) -> new AdminConversation(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("username"),
                rs.getLong("corpus_id"),
                rs.getString("corpus_name"),
                rs.getString("persona_sender"),
                rs.getString("title"),
                rs.getLong("message_count"),
                rs.getLong("total_tokens"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class)), safeLimit);
    }

    private long queryLong(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0L : value;
    }
}
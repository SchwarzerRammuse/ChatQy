package com.chatqy.retrieval;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

/**
 * 基于 MySQL InnoDB FULLTEXT（ngram 分词）的关键词召回。
 *
 * <p>只召回已经写入 Qdrant 的切片（embedding_status='indexed' 且有 qdrant_point_id），
 * 与 dense 分支保持同一候选集合；按 MATCH ... AGAINST 的相关度降序取 keywordTopK 条。
 * 带人设会话同时按 (corpus_id, speaker) 过滤，避免跨语料/跨发言人串台。</p>
 */
@Service
public class KeywordChunkRetrievalService implements KeywordRetriever {

    private static final Logger log = LoggerFactory.getLogger(KeywordChunkRetrievalService.class);

    private static final String BASE_SQL = """
            SELECT ch.id, ch.corpus_id, ch.chunk_index, ch.text, ch.token_count,
                   ch.start_time, ch.end_time, ch.speakers, ch.qdrant_point_id,
                   MATCH(ch.text) AGAINST (? IN NATURAL LANGUAGE MODE) AS kw_score
            FROM chunk ch
            WHERE ch.embedding_status = 'indexed'
              AND ch.qdrant_point_id IS NOT NULL
              AND MATCH(ch.text) AGAINST (? IN NATURAL LANGUAGE MODE)
            """;

    private final JdbcTemplate jdbcTemplate;

    public KeywordChunkRetrievalService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate 不能为空");
    }

    @Override
    public List<RetrievedChunk> search(
            String query,
            int topK,
            List<SpeakerScope> speakerScopes,
            List<String> speakers) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("关键词召回 query 不能为空");
        }
        if (topK <= 0) {
            throw new IllegalArgumentException("关键词召回 topK 必须大于 0");
        }
        if (speakerScopes != null && speakerScopes.isEmpty()) {
            log.info("人设会话没有任何发言人映射，关键词召回直接返回空");
            return List.of();
        }

        StringBuilder sql = new StringBuilder(BASE_SQL);
        List<Object> args = new ArrayList<>();
        String trimmedQuery = query.trim();
        args.add(trimmedQuery);
        args.add(trimmedQuery);

        if (speakerScopes != null) {
            sql.append(" AND (");
            for (int i = 0; i < speakerScopes.size(); i++) {
                if (i > 0) {
                    sql.append(" OR ");
                }
                sql.append("(ch.corpus_id = ? AND JSON_CONTAINS(ch.speakers, JSON_QUOTE(?)))");
                SpeakerScope scope = speakerScopes.get(i);
                args.add(scope.corpusId());
                args.add(scope.speaker());
            }
            sql.append(")");
        } else if (speakers != null && !speakers.isEmpty()) {
            sql.append(" AND (");
            for (int i = 0; i < speakers.size(); i++) {
                if (i > 0) {
                    sql.append(" OR ");
                }
                sql.append("JSON_CONTAINS(ch.speakers, JSON_QUOTE(?))");
                args.add(speakers.get(i).trim());
            }
            sql.append(")");
        }

        sql.append(" ORDER BY kw_score DESC, ch.id ASC LIMIT ?");
        args.add(topK);

        try {
            List<RetrievedChunk> results = jdbcTemplate.query(
                    sql.toString(), (rs, rowNum) -> mapRow(rs), args.toArray());
            log.info("关键词召回完成：topK={}，命中={}，personaScoped={}",
                    topK, results.size(), speakerScopes != null);
            return results;
        } catch (RuntimeException ex) {
            throw new RetrievalException("关键词召回失败，topK=" + topK, ex);
        }
    }

    private static RetrievedChunk mapRow(ResultSet rs) throws SQLException {
        List<String> speakers = parseSpeakers(rs.getString("speakers"));
        LocalDateTime start = rs.getObject("start_time", LocalDateTime.class);
        LocalDateTime end = rs.getObject("end_time", LocalDateTime.class);
        return new RetrievedChunk(
                rs.getString("qdrant_point_id"),
                rs.getLong("id"),
                rs.getLong("corpus_id"),
                rs.getInt("chunk_index"),
                rs.getString("text"),
                rs.getInt("token_count"),
                speakers,
                start,
                end,
                rs.getDouble("kw_score"));
    }

    private static List<String> parseSpeakers(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            String[] values = JsonMapper.shared().readValue(json, String[].class);
            return values == null ? List.of() : List.of(values);
        } catch (RuntimeException ex) {
            throw new RetrievalException("chunk.speakers 不是合法 JSON 数组: " + json, ex);
        }
    }
}
package com.chatqy.evaluation;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 评测问题 / 期望切片 / 运行结果的 MySQL 存取。 */
@Repository
public class EvaluationRepository {

    private final JdbcTemplate jdbcTemplate;

    public EvaluationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public long createQuestion(String question, List<Long> expectedChunkIds, Long createdBy) {
        long questionId = insertQuestion(question, createdBy);
        replaceExpectedChunks(questionId, expectedChunkIds);
        return questionId;
    }

    private long insertQuestion(String question, Long createdBy) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO evaluation_question (question, created_by) VALUES (?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, question);
            if (createdBy == null) {
                ps.setNull(2, Types.BIGINT);
            } else {
                ps.setLong(2, createdBy);
            }
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 evaluation_question 后未取得自增 id");
        }
        return key.longValue();
    }

    @Transactional
    public void updateQuestion(long questionId, String question, List<Long> expectedChunkIds) {
        int updated = jdbcTemplate.update(
                "UPDATE evaluation_question SET question = ? WHERE id = ?", question, questionId);
        if (updated != 1) {
            throw new IllegalStateException("更新评测问题失败，questionId=" + questionId);
        }
        replaceExpectedChunks(questionId, expectedChunkIds);
    }

    public void replaceExpectedChunks(long questionId, List<Long> expectedChunkIds) {
        jdbcTemplate.update("DELETE FROM evaluation_expected_chunk WHERE question_id = ?", questionId);
        if (expectedChunkIds == null || expectedChunkIds.isEmpty()) {
            return;
        }
        List<Object[]> args = new ArrayList<>();
        for (Long chunkId : expectedChunkIds) {
            args.add(new Object[] {questionId, chunkId});
        }
        jdbcTemplate.batchUpdate(
                "INSERT INTO evaluation_expected_chunk (question_id, chunk_id) VALUES (?, ?)", args);
    }

    public void deleteQuestion(long questionId) {
        jdbcTemplate.update("DELETE FROM evaluation_question WHERE id = ?", questionId);
    }

    public Optional<EvaluationQuestionDetail> findQuestion(long questionId) {
        List<EvaluationQuestionDetail> rows = jdbcTemplate.query(
                "SELECT id, question, created_by, created_at, updated_at "
                        + "FROM evaluation_question WHERE id = ?",
                (rs, rowNum) -> mapQuestion(rs),
                questionId);
        return rows.stream().findFirst().map(this::withExpected);
    }

    public List<EvaluationQuestionDetail> listQuestions() {
        List<EvaluationQuestionDetail> base = jdbcTemplate.query(
                "SELECT id, question, created_by, created_at, updated_at "
                        + "FROM evaluation_question ORDER BY id DESC",
                (rs, rowNum) -> mapQuestion(rs));
        return base.stream().map(this::withExpected).toList();
    }

    public long countQuestions() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM evaluation_question", Long.class);
        return count == null ? 0L : count;
    }

    public long insertRun(
            String batchId,
            long questionId,
            Long ranBy,
            String paramsJson,
            String metricsJson,
            String retrievedJson) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO evaluation_run (
                        batch_id, question_id, ran_by,
                        params_json, metrics_json, retrieved_json
                    ) VALUES (?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, batchId);
            ps.setLong(2, questionId);
            if (ranBy == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, ranBy);
            }
            ps.setString(4, paramsJson);
            ps.setString(5, metricsJson);
            ps.setString(6, retrievedJson);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 evaluation_run 后未取得自增 id");
        }
        return key.longValue();
    }

    public Optional<String> findLatestBatchId() {
        List<String> rows = jdbcTemplate.query(
                "SELECT batch_id FROM evaluation_run ORDER BY id DESC LIMIT 1",
                (rs, rowNum) -> rs.getString("batch_id"));
        return rows.stream().findFirst();
    }

    public List<EvaluationRunRow> listRunsByBatch(String batchId) {
        return jdbcTemplate.query("""
                SELECT id, batch_id, question_id, ran_by,
                       params_json, metrics_json, retrieved_json, created_at
                FROM evaluation_run WHERE batch_id = ? ORDER BY id
                """, (rs, rowNum) -> mapRun(rs), batchId);
    }

    public List<EvaluationRunRow> listRunsByQuestion(long questionId, int limit) {
        return jdbcTemplate.query("""
                SELECT id, batch_id, question_id, ran_by,
                       params_json, metrics_json, retrieved_json, created_at
                FROM evaluation_run WHERE question_id = ? ORDER BY id DESC LIMIT ?
                """, (rs, rowNum) -> mapRun(rs), questionId, Math.max(1, Math.min(limit, 100)));
    }

    public long countRuns() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM evaluation_run", Long.class);
        return count == null ? 0L : count;
    }

    private EvaluationQuestionDetail mapQuestion(ResultSet rs) throws SQLException {
        return new EvaluationQuestionDetail(
                rs.getLong("id"),
                rs.getString("question"),
                List.of(),
                rs.getObject("created_by") == null ? null : rs.getLong("created_by"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private EvaluationQuestionDetail withExpected(EvaluationQuestionDetail base) {
        List<Long> expected = jdbcTemplate.query(
                "SELECT chunk_id FROM evaluation_expected_chunk WHERE question_id = ? ORDER BY chunk_id",
                (rs, rowNum) -> rs.getLong("chunk_id"),
                base.id());
        return new EvaluationQuestionDetail(
                base.id(), base.question(), expected,
                base.createdBy(), base.createdAt(), base.updatedAt());
    }

    private static EvaluationRunRow mapRun(ResultSet rs) throws SQLException {
        return new EvaluationRunRow(
                rs.getLong("id"),
                rs.getString("batch_id"),
                rs.getLong("question_id"),
                rs.getObject("ran_by") == null ? null : rs.getLong("ran_by"),
                rs.getString("params_json"),
                rs.getString("metrics_json"),
                rs.getString("retrieved_json"),
                rs.getObject("created_at", LocalDateTime.class));
    }
}
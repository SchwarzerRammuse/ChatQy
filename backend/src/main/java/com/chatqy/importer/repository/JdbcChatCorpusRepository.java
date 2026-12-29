package com.chatqy.importer.repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/** MySQL 版语料导入 Repository。 */
@Repository
public class JdbcChatCorpusRepository implements CorpusRepository {

    private static final String INSERT_CORPUS_SQL = """
            INSERT INTO corpus_file (
                name, platform, chat_type, external_conversation_id, relative_path,
                file_hash, file_size, exported_at, declared_message_count, parsed_message_count,
                chunk_count, self_sender, status, error_message, created_by
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_MESSAGE_SQL = """
            INSERT INTO corpus_message (
                corpus_id, seq, message_time, sender, content_raw, content_text,
                msg_type, is_placeholder, quote_sender, quote_time, quote_text, msg_hash
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String INSERT_CHUNK_SQL = """
            INSERT INTO chunk (
                corpus_id, chunk_index, text, token_count, start_time, end_time,
                speakers, message_ids, content_hash, qdrant_point_id, embedding_status
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcChatCorpusRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public long insertCorpusFile(CorpusFileRecord record) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(INSERT_CORPUS_SQL, Statement.RETURN_GENERATED_KEYS);
            int i = 1;
            setString(ps, i++, record.name());
            setString(ps, i++, record.platform());
            setString(ps, i++, record.chatType());
            setString(ps, i++, record.externalConversationId());
            setString(ps, i++, record.relativePath());
            setString(ps, i++, record.fileHash());
            ps.setLong(i++, record.fileSize());
            setDateTime(ps, i++, record.exportedAt());
            ps.setInt(i++, record.declaredMessageCount());
            ps.setInt(i++, record.parsedMessageCount());
            ps.setInt(i++, record.chunkCount());
            setString(ps, i++, record.selfSender());
            setString(ps, i++, record.status());
            ps.setNull(i++, Types.VARCHAR);
            setLong(ps, i, record.createdBy());
            return ps;
        }, keyHolder);

        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 corpus_file 后未取得自增 id");
        }
        return key.longValue();
    }

    @Override
    public void insertMessages(long corpusId, List<CorpusMessageRecord> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(INSERT_MESSAGE_SQL, new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                CorpusMessageRecord m = messages.get(index);
                int i = 1;
                ps.setLong(i++, corpusId);
                ps.setInt(i++, m.seq());
                setDateTime(ps, i++, m.messageTime());
                setString(ps, i++, m.sender());
                setString(ps, i++, m.contentRaw());
                setString(ps, i++, m.contentText());
                setString(ps, i++, m.msgType());
                ps.setInt(i++, m.placeholder() ? 1 : 0);
                setString(ps, i++, m.quoteSender());
                setTime(ps, i++, m.quoteTime());
                setString(ps, i++, m.quoteText());
                setString(ps, i, m.msgHash());
            }

            @Override
            public int getBatchSize() {
                return messages.size();
            }
        });
    }

    @Override
    public Map<Integer, Long> findMessageIdsBySeq(long corpusId) {
        Map<Integer, Long> result = new LinkedHashMap<>();
        jdbcTemplate.query(
                "SELECT seq, id FROM corpus_message WHERE corpus_id = ? ORDER BY seq",
                rs -> {
                    result.put(rs.getInt("seq"), rs.getLong("id"));
                },
                corpusId);
        return result;
    }

    @Override
    public void insertChunks(long corpusId, List<ChunkRecord> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(INSERT_CHUNK_SQL, new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int index) throws SQLException {
                ChunkRecord chunk = chunks.get(index);
                int i = 1;
                ps.setLong(i++, corpusId);
                ps.setInt(i++, chunk.chunkIndex());
                ps.setString(i++, chunk.text());
                ps.setInt(i++, chunk.tokenCount());
                setDateTime(ps, i++, chunk.startTime());
                setDateTime(ps, i++, chunk.endTime());
                ps.setString(i++, JsonArrays.stringArray(chunk.speakers()));
                ps.setString(i++, JsonArrays.longArray(chunk.messageIds()));
                setString(ps, i++, chunk.contentHash());
                ps.setNull(i++, Types.BIGINT);
                setString(ps, i, chunk.embeddingStatus() == null ? "pending" : chunk.embeddingStatus());
            }

            @Override
            public int getBatchSize() {
                return chunks.size();
            }
        });
    }

    @Override
    public void updateCorpusStatus(long corpusId, String status, int chunkCount, String errorMessage) {
        jdbcTemplate.update(
                "UPDATE corpus_file SET status = ?, chunk_count = ?, error_message = ? WHERE id = ?",
                status, chunkCount, errorMessage, corpusId);
    }

    private static void setString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static void setLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    private static void setDateTime(PreparedStatement ps, int index, LocalDateTime value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIMESTAMP);
        } else {
            ps.setObject(index, value);
        }
    }

    private static void setTime(PreparedStatement ps, int index, LocalTime value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.TIME);
        } else {
            ps.setObject(index, value);
        }
    }
}
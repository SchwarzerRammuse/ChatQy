package com.chatqy.member;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.chatqy.retrieval.SpeakerScope;

/** MySQL 版群友与发言人映射 Repository。 */
@Repository
public class JdbcMemberRepository implements MemberRepository {

    private static final String SELECT_MEMBER_SQL = """
            SELECT id, name, created_at, updated_at FROM group_member WHERE id = ?
            """;

    private static final String SELECT_MEMBER_BY_NAME_SQL = """
            SELECT id, name, created_at, updated_at FROM group_member WHERE name = ?
            """;

    private static final String SELECT_MEMBERS_SQL = """
            SELECT id, name, created_at, updated_at FROM group_member ORDER BY id
            """;

    private static final String SELECT_SPEAKER_ROWS_SQL = """
            SELECT cm.corpus_id, cf.name AS corpus_name, cm.sender AS speaker,
                   COUNT(*) AS message_count, gm.id AS member_id, gm.name AS member_name
            FROM corpus_message cm
            JOIN corpus_file cf ON cf.id = cm.corpus_id
            LEFT JOIN corpus_speaker_member csm
                   ON csm.corpus_id = cm.corpus_id AND csm.speaker = cm.sender
            LEFT JOIN group_member gm ON gm.id = csm.member_id
            WHERE cm.sender IS NOT NULL AND TRIM(cm.sender) <> ''
              %s
            GROUP BY cm.corpus_id, cf.name, cm.sender, gm.id, gm.name
            ORDER BY cf.name ASC, message_count DESC, cm.sender ASC
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcMemberRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<GroupMember> listMembers() {
        return jdbcTemplate.query(SELECT_MEMBERS_SQL, (rs, rowNum) -> mapMember(rs));
    }

    @Override
    public Optional<GroupMember> findMember(long id) {
        return jdbcTemplate.query(SELECT_MEMBER_SQL, (rs, rowNum) -> mapMember(rs), id)
                .stream().findFirst();
    }

    @Override
    public Optional<GroupMember> findMemberByName(String name) {
        return jdbcTemplate.query(SELECT_MEMBER_BY_NAME_SQL, (rs, rowNum) -> mapMember(rs), name)
                .stream().findFirst();
    }

    @Override
    public long insertMember(String name) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO group_member (name) VALUES (?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("插入 group_member 后未取得自增 id");
        }
        return key.longValue();
    }

    @Override
    public void updateMember(long id, String name) {
        jdbcTemplate.update("UPDATE group_member SET name = ? WHERE id = ?", name, id);
    }

    @Override
    public void deleteMember(long id) {
        jdbcTemplate.update("DELETE FROM group_member WHERE id = ?", id);
    }

    @Override
    public List<MemberSpeakerRow> listSpeakerRows(Long corpusId) {
        if (corpusId == null) {
            return jdbcTemplate.query(
                    SELECT_SPEAKER_ROWS_SQL.formatted(""),
                    (rs, rowNum) -> mapSpeakerRow(rs));
        }
        return jdbcTemplate.query(
                SELECT_SPEAKER_ROWS_SQL.formatted("AND cm.corpus_id = ?"),
                (rs, rowNum) -> mapSpeakerRow(rs),
                corpusId);
    }

    @Override
    public List<SpeakerScope> listSpeakerScopes(long memberId) {
        return jdbcTemplate.query("""
                SELECT corpus_id, speaker
                FROM corpus_speaker_member
                WHERE member_id = ?
                ORDER BY corpus_id ASC, speaker ASC
                """,
                (rs, rowNum) -> new SpeakerScope(
                        rs.getLong("corpus_id"), rs.getString("speaker")),
                memberId);
    }

    @Override
    public void upsertMapping(long corpusId, String speaker, long memberId) {
        jdbcTemplate.update("""
                INSERT INTO corpus_speaker_member (corpus_id, speaker, member_id)
                VALUES (?, ?, ?)
                ON DUPLICATE KEY UPDATE member_id = VALUES(member_id)
                """, corpusId, speaker, memberId);
    }

    @Override
    public boolean deleteMapping(long corpusId, String speaker) {
        return jdbcTemplate.update(
                "DELETE FROM corpus_speaker_member WHERE corpus_id = ? AND speaker = ?",
                corpusId, speaker) > 0;
    }

    @Override
    public boolean speakerExists(long corpusId, String speaker) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM corpus_message WHERE corpus_id = ? AND sender = ? LIMIT 1",
                Long.class, corpusId, speaker);
        return count != null && count > 0;
    }

    @Override
    public boolean corpusExists(long corpusId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM corpus_file WHERE id = ?", Long.class, corpusId);
        return count != null && count > 0;
    }

    @Override
    public int countMappingsByMember(long memberId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM corpus_speaker_member WHERE member_id = ?",
                Integer.class, memberId);
        return count == null ? 0 : count;
    }

    private static GroupMember mapMember(ResultSet rs) throws SQLException {
        return new GroupMember(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }

    private static MemberSpeakerRow mapSpeakerRow(ResultSet rs) throws SQLException {
        Long memberId = rs.getObject("member_id") == null ? null : rs.getLong("member_id");
        return new MemberSpeakerRow(
                rs.getLong("corpus_id"),
                rs.getString("corpus_name"),
                rs.getString("speaker"),
                rs.getLong("message_count"),
                memberId,
                rs.getString("member_name"));
    }
}
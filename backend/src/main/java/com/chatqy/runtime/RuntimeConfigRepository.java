package com.chatqy.runtime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** runtime_config 表的 JDBC 读写。 */
@Repository
public class RuntimeConfigRepository {

    private final JdbcTemplate jdbcTemplate;

    public RuntimeConfigRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<RuntimeConfigEntry> findAll() {
        return jdbcTemplate.query(
                "SELECT id, scope, scope_id, config_type, config_key, config_value, updated_at "
                        + "FROM runtime_config ORDER BY scope, scope_id, config_type, config_key",
                (rs, rowNum) -> map(rs));
    }

    public List<RuntimeConfigEntry> findByScope(String scope, long scopeId) {
        return jdbcTemplate.query(
                "SELECT id, scope, scope_id, config_type, config_key, config_value, updated_at "
                        + "FROM runtime_config WHERE scope = ? AND scope_id = ? ORDER BY config_key",
                (rs, rowNum) -> map(rs),
                scope, scopeId);
    }

    public Optional<RuntimeConfigEntry> find(String scope, long scopeId, String configKey) {
        List<RuntimeConfigEntry> rows = jdbcTemplate.query(
                "SELECT id, scope, scope_id, config_type, config_key, config_value, updated_at "
                        + "FROM runtime_config WHERE scope = ? AND scope_id = ? AND config_key = ?",
                (rs, rowNum) -> map(rs),
                scope, scopeId, configKey);
        return rows.stream().findFirst();
    }

    public void upsert(String scope, long scopeId, String configType, String configKey, String configValue) {
        jdbcTemplate.update("""
                INSERT INTO runtime_config (scope, scope_id, config_type, config_key, config_value)
                VALUES (?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                  config_type = VALUES(config_type),
                  config_value = VALUES(config_value)
                """, scope, scopeId, configType, configKey, configValue);
    }

    public void delete(String scope, long scopeId, String configKey) {
        jdbcTemplate.update(
                "DELETE FROM runtime_config WHERE scope = ? AND scope_id = ? AND config_key = ?",
                scope, scopeId, configKey);
    }

    private static RuntimeConfigEntry map(ResultSet rs) throws SQLException {
        return new RuntimeConfigEntry(
                rs.getLong("id"),
                rs.getString("scope"),
                rs.getLong("scope_id"),
                rs.getString("config_type"),
                rs.getString("config_key"),
                rs.getString("config_value"),
                rs.getObject("updated_at", LocalDateTime.class));
    }
}
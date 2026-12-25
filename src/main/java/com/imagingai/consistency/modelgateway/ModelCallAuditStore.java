package com.imagingai.consistency.modelgateway;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 模型调用审计表：每次调用留痕六字段，供事后核对「送了什么、调了哪个模型、是否降级」。 */
public final class ModelCallAuditStore implements AutoCloseable {

    private final Connection conn;

    public ModelCallAuditStore(String jdbcUrl) throws SQLException {
        this.conn = DriverManager.getConnection(jdbcUrl);
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS model_call_audit ("
                    + "request_id TEXT PRIMARY KEY, "
                    + "model TEXT NOT NULL, "
                    + "prompt_hash TEXT NOT NULL, "
                    + "latency_ms INTEGER NOT NULL, "
                    + "usage TEXT NOT NULL, "
                    + "degraded INTEGER NOT NULL, "
                    + "error_code TEXT, "
                    + "called_at TEXT NOT NULL)");
        }
    }

    public void record(AuditCallMetadata m) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR REPLACE INTO model_call_audit "
                        + "(request_id, model, prompt_hash, latency_ms, usage, degraded, error_code, called_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, m.requestId());
            ps.setString(2, m.model());
            ps.setString(3, m.promptHash());
            ps.setLong(4, m.latencyMs());
            ps.setString(5, m.usage());
            ps.setInt(6, m.degraded() ? 1 : 0);
            ps.setString(7, m.errorCode());
            ps.setString(8, m.calledAt().toString());
            ps.executeUpdate();
        }
    }

    public List<AuditCallMetadata> listAll() throws SQLException {
        List<AuditCallMetadata> out = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT request_id, model, prompt_hash, latency_ms, usage, degraded, error_code, called_at "
                             + "FROM model_call_audit ORDER BY called_at, request_id")) {
            while (rs.next()) {
                out.add(new AuditCallMetadata(rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getLong(4), rs.getString(5), rs.getInt(6) == 1,
                        rs.getString(7), Instant.parse(rs.getString(8))));
            }
        }
        return out;
    }

    public int count() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM model_call_audit")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Override
    public void close() throws SQLException {
        conn.close();
    }
}

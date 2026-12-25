package com.imagingai.consistency.merge;

import com.imagingai.consistency.modelgateway.MergeConclusion;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

/** 归并结论表：SQLite 落库，键命中即可重放，不调用模型。 */
public final class MergeCacheStore implements AutoCloseable {

    private final Connection conn;

    public MergeCacheStore(String jdbcUrl) throws SQLException {
        this.conn = DriverManager.getConnection(jdbcUrl);
        initSchema();
    }

    private void initSchema() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS semantic_merge_cache ("
                    + "cache_key TEXT PRIMARY KEY, "
                    + "canonical_site TEXT NOT NULL, "
                    + "reason TEXT NOT NULL, "
                    + "model_name TEXT NOT NULL, "
                    + "prompt_hash TEXT NOT NULL, "
                    + "generated_at TEXT NOT NULL)");
        }
    }

    public Optional<MergeConclusion> get(String key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT cache_key, canonical_site, reason, model_name, prompt_hash, generated_at "
                        + "FROM semantic_merge_cache WHERE cache_key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new MergeConclusion(
                        rs.getString(1), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getString(6)));
            }
        }
    }

    public void put(MergeConclusion conclusion) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR REPLACE INTO semantic_merge_cache "
                        + "(cache_key, canonical_site, reason, model_name, prompt_hash, generated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, conclusion.cacheKey());
            ps.setString(2, conclusion.canonicalSite());
            ps.setString(3, conclusion.reason());
            ps.setString(4, conclusion.modelName());
            ps.setString(5, conclusion.promptHash());
            ps.setString(6, conclusion.generatedAt());
            ps.executeUpdate();
        }
    }

    public int count() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM semantic_merge_cache")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    @Override
    public void close() throws SQLException {
        conn.close();
    }
}

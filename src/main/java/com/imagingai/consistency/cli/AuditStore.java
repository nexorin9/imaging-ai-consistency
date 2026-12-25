package com.imagingai.consistency.cli;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 审计记录：沿用 dcm4che-audit 的 EventOutcomeIndicator 0 / 4 / 8 / 12 四档结果等级，
 * 事件码换为院内语义 BATCH_ASSESS / OBJECT_FETCH / WRITE_BACK。
 *
 * <p>字段：谁 / 何时 / 什么批次 / 什么模型版本 / 取数行数 / 对拍结论数 /
 * 确认人 / 回执号 / 失败与降级计数。</p>
 */
public final class AuditStore implements AutoCloseable {

    public static final String EVENT_BATCH_ASSESS = "BATCH_ASSESS";
    public static final String EVENT_OBJECT_FETCH = "OBJECT_FETCH";
    public static final String EVENT_WRITE_BACK = "WRITE_BACK";

    public static final int SUCCESS = 0;
    public static final int MINOR_FAILURE = 4;
    public static final int SERIOUS_FAILURE = 8;
    public static final int MAJOR_FAILURE = 12;
    private static final Set<Integer> LEVELS = Set.of(SUCCESS, MINOR_FAILURE, SERIOUS_FAILURE, MAJOR_FAILURE);

    private final Connection conn;

    public AuditStore(String jdbcUrl) throws SQLException {
        this.conn = DriverManager.getConnection(jdbcUrl);
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS audit_events ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT, event_code TEXT NOT NULL, "
                    + "outcome INTEGER NOT NULL, actor TEXT NOT NULL, at TEXT NOT NULL, "
                    + "batch_id TEXT NOT NULL, model_version TEXT NOT NULL, "
                    + "fetched_rows INTEGER NOT NULL, verdict_count INTEGER NOT NULL, "
                    + "confirmed_by TEXT NOT NULL, receipt_no TEXT NOT NULL, "
                    + "failed_count INTEGER NOT NULL, degraded_count INTEGER NOT NULL, "
                    + "detail TEXT NOT NULL)");
        }
    }

    public void record(AuditEvent event) throws SQLException {
        if (!LEVELS.contains(event.outcome())) {
            throw new IllegalArgumentException("结果等级必须落在 0 / 4 / 8 / 12：" + event.outcome());
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO audit_events (event_code, outcome, actor, at, batch_id, model_version, "
                        + "fetched_rows, verdict_count, confirmed_by, receipt_no, failed_count, "
                        + "degraded_count, detail) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, event.eventCode());
            ps.setInt(2, event.outcome());
            ps.setString(3, event.actor());
            ps.setString(4, event.at());
            ps.setString(5, event.batchId());
            ps.setString(6, event.modelVersion());
            ps.setInt(7, event.fetchedRows());
            ps.setInt(8, event.verdictCount());
            ps.setString(9, event.confirmedBy());
            ps.setString(10, event.receiptNo());
            ps.setInt(11, event.failedCount());
            ps.setInt(12, event.degradedCount());
            ps.setString(13, event.detail());
            ps.executeUpdate();
        }
    }

    public List<AuditEvent> listByBatch(String batchId) throws SQLException {
        List<AuditEvent> events = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT event_code, outcome, actor, at, batch_id, model_version, fetched_rows, "
                        + "verdict_count, confirmed_by, receipt_no, failed_count, degraded_count, detail "
                        + "FROM audit_events WHERE batch_id = ? ORDER BY id")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    events.add(new AuditEvent(rs.getString(1), rs.getInt(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7),
                            rs.getInt(8), rs.getString(9), rs.getString(10), rs.getInt(11),
                            rs.getInt(12), rs.getString(13)));
                }
            }
        }
        return events;
    }

    public record AuditEvent(String eventCode, int outcome, String actor, String at,
                             String batchId, String modelVersion, int fetchedRows, int verdictCount,
                             String confirmedBy, String receiptNo, int failedCount,
                             int degradedCount, String detail) {
        public static AuditEvent of(String eventCode, int outcome, String actor, String batchId,
                                    String modelVersion, int fetchedRows, int verdictCount,
                                    String confirmedBy, String receiptNo, int failedCount,
                                    int degradedCount, String detail) {
            return new AuditEvent(eventCode, outcome, actor, Instant.now().toString(), batchId,
                    modelVersion, fetchedRows, verdictCount, confirmedBy, receiptNo,
                    failedCount, degradedCount, detail);
        }

        public String line() {
            return "AUDIT event=" + eventCode + " outcome=" + outcome
                    + " actor=" + actor + " at=" + at
                    + " batch_id=" + batchId + " model_version=" + modelVersion
                    + " fetched_rows=" + fetchedRows + " verdict_count=" + verdictCount
                    + " confirmed_by=" + confirmedBy + " receipt_no=" + receiptNo
                    + " failed_count=" + failedCount + " degraded_count=" + degradedCount
                    + " detail=" + detail;
        }
    }

    @Override
    public void close() throws SQLException {
        conn.close();
    }
}

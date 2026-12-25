package com.imagingai.consistency.state;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 状态库 state.db：批次 / 检查 / 对拍结论 / 人工改判 / 写回回执号 五类表 + 幂等迁移。
 *
 * <p>迁移记录版本号于 schema_version，重复执行不报错且版本号单调；
 * 另存 state_audit 记录每次跃迁（含被拒绝的非法跃迁）与部分就绪的缺失清单。</p>
 */
public final class StateStore implements AutoCloseable {

    public static final int CURRENT_VERSION = 4;
    private final Connection conn;

    public StateStore(String jdbcUrl) throws SQLException {
        this.conn = DriverManager.getConnection(jdbcUrl);
        migrate();
    }

    /** 幂等迁移：已到最新版本时直接返回，不重复执行 DDL。 */
    public int migrate() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS schema_version ("
                    + "version INTEGER PRIMARY KEY, applied_at TEXT NOT NULL)");
            int current = schemaVersion();
            if (current >= CURRENT_VERSION) {
                return current;
            }
            for (int v = current + 1; v <= CURRENT_VERSION; v++) {
                applyMigration(v, st);
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO schema_version (version, applied_at) VALUES (?, ?)")) {
                    ps.setInt(1, v);
                    ps.setString(2, Instant.now().toString());
                    ps.executeUpdate();
                }
            }
            return CURRENT_VERSION;
        }
    }

    private void applyMigration(int version, Statement st) throws SQLException {
        if (version == 4) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS compensation_queue ("
                    + "queue_id INTEGER PRIMARY KEY AUTOINCREMENT, "
                    + "idem_key TEXT NOT NULL UNIQUE, batch_id TEXT NOT NULL, "
                    + "exam_no TEXT NOT NULL, payload TEXT NOT NULL, "
                    + "error_code TEXT NOT NULL, reason TEXT NOT NULL, "
                    + "retry_count INTEGER NOT NULL DEFAULT 0, "
                    + "next_attempt_at TEXT NOT NULL, state TEXT NOT NULL DEFAULT 'PENDING_COMPENSATION', "
                    + "updated_at TEXT NOT NULL)");
            return;
        }
        if (version == 3) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS idempotency_keys ("
                    + "idem_key TEXT PRIMARY KEY, batch_id TEXT NOT NULL, "
                    + "model_version TEXT NOT NULL, exam_no TEXT NOT NULL, "
                    + "created_at TEXT NOT NULL)");
            st.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS idx_verdict_batch_exam "
                    + "ON verdicts (batch_id, exam_no)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS callback_events ("
                    + "event_id TEXT PRIMARY KEY, batch_id TEXT, accepted_at TEXT NOT NULL)");
            return;
        }
        if (version == 2) {
            addColumnIfMissing(st, "verdicts", "review_status", "TEXT DEFAULT 'DRAFT'");
            addColumnIfMissing(st, "verdicts", "confirmed_by", "TEXT");
            addColumnIfMissing(st, "verdicts", "confirmed_at", "TEXT");
            return;
        }
        if (version == 1) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS batches ("
                    + "batch_id TEXT PRIMARY KEY, model_name TEXT, model_version TEXT, "
                    + "planned_count INTEGER NOT NULL, state TEXT NOT NULL, "
                    + "created_at TEXT NOT NULL, updated_at TEXT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS exams ("
                    + "batch_id TEXT NOT NULL, exam_no TEXT NOT NULL, study_uid_hash TEXT, "
                    + "accession_no TEXT, state TEXT NOT NULL, "
                    + "PRIMARY KEY (batch_id, exam_no))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS verdicts ("
                    + "verdict_id TEXT PRIMARY KEY, batch_id TEXT NOT NULL, exam_no TEXT NOT NULL, "
                    + "overall TEXT NOT NULL, rule_ids TEXT, report_evidence TEXT, ai_evidence TEXT, "
                    + "state TEXT NOT NULL, created_at TEXT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS amendments ("
                    + "amendment_id TEXT PRIMARY KEY, verdict_id TEXT NOT NULL, "
                    + "original_verdict TEXT NOT NULL, original_basis TEXT NOT NULL, "
                    + "amended_verdict TEXT NOT NULL, amended_by TEXT NOT NULL, "
                    + "amended_at TEXT NOT NULL, reason TEXT NOT NULL, action TEXT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS writeback_receipts ("
                    + "receipt_id TEXT PRIMARY KEY, batch_id TEXT NOT NULL, exam_no TEXT NOT NULL, "
                    + "idempotency_key TEXT NOT NULL UNIQUE, receipt_no TEXT NOT NULL, "
                    + "verdict TEXT NOT NULL, written_at TEXT NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS state_audit ("
                    + "audit_id INTEGER PRIMARY KEY AUTOINCREMENT, batch_id TEXT NOT NULL, "
                    + "from_state TEXT, to_state TEXT, accepted INTEGER NOT NULL, "
                    + "actor TEXT, note TEXT, at TEXT NOT NULL)");
        }
    }

    private void addColumnIfMissing(Statement st, String table, String column, String ddl)
            throws SQLException {
        try (ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    return;
                }
            }
        }
        st.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + ddl);
    }

    public String reviewStatusOf(String verdictId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT review_status FROM verdicts WHERE verdict_id = ?")) {
            ps.setString(1, verdictId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("结论不存在：" + verdictId);
                }
                return rs.getString(1) == null ? "DRAFT" : rs.getString(1);
            }
        }
    }

    public String overallOf(String verdictId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT overall FROM verdicts WHERE verdict_id = ?")) {
            ps.setString(1, verdictId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("结论不存在：" + verdictId);
                }
                return rs.getString(1);
            }
        }
    }

    public void setReviewStatus(String verdictId, String status, String reviewer) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE verdicts SET review_status = ?, confirmed_by = ?, confirmed_at = ? WHERE verdict_id = ?")) {
            ps.setString(1, status);
            ps.setString(2, reviewer);
            ps.setString(3, Instant.now().toString());
            ps.setString(4, verdictId);
            ps.executeUpdate();
        }
    }

    public List<String> verdictIdsOf(String batchId) throws SQLException {
        List<String> ids = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT verdict_id FROM verdicts WHERE batch_id = ? ORDER BY verdict_id")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            }
        }
        return ids;
    }

    public int countAmendments(String verdictId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM amendments WHERE verdict_id = ?")) {
            ps.setString(1, verdictId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public List<String> amendmentsOf(String verdictId) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT action, original_verdict, original_basis, amended_verdict, amended_by, reason, amended_at "
                        + "FROM amendments WHERE verdict_id = ? ORDER BY amendment_id")) {
            ps.setString(1, verdictId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3)
                            + "->" + rs.getString(4) + "|" + rs.getString(5) + "|"
                            + rs.getString(6) + "|" + rs.getString(7));
                }
            }
        }
        return rows;
    }

    public void insertAmendment(String amendmentId, String verdictId, String originalVerdict,
                                String originalBasis, String amendedVerdict, String reviewer,
                                String reason, String action) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO amendments (amendment_id, verdict_id, original_verdict, original_basis, "
                        + "amended_verdict, amended_by, amended_at, reason, action) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, amendmentId);
            ps.setString(2, verdictId);
            ps.setString(3, originalVerdict);
            ps.setString(4, originalBasis);
            ps.setString(5, amendedVerdict);
            ps.setString(6, reviewer);
            ps.setString(7, Instant.now().toString());
            ps.setString(8, reason);
            ps.setString(9, action);
            ps.executeUpdate();
        }
    }

    public void updateOverall(String verdictId, String overall) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE verdicts SET overall = ? WHERE verdict_id = ?")) {
            ps.setString(1, overall);
            ps.setString(2, verdictId);
            ps.executeUpdate();
        }
    }

    /** 幂等键落库：同键第二次登记返回 false，不产生第二条记录。 */
    public boolean registerIdempotencyKey(String idemKey, String batchId, String modelVersion,
                                          String examNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO idempotency_keys "
                        + "(idem_key, batch_id, model_version, exam_no, created_at) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, idemKey);
            ps.setString(2, batchId);
            ps.setString(3, modelVersion);
            ps.setString(4, examNo);
            ps.setString(5, Instant.now().toString());
            return ps.executeUpdate() == 1;
        }
    }

    public boolean hasIdempotencyKey(String idemKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM idempotency_keys WHERE idem_key = ?")) {
            ps.setString(1, idemKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /** IM 回调 event_id 去重：重复投递返回 false，不产生第二次状态跃迁。 */
    public boolean acceptCallbackEvent(String eventId, String batchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO callback_events (event_id, batch_id, accepted_at) VALUES (?, ?, ?)")) {
            ps.setString(1, eventId);
            ps.setString(2, batchId);
            ps.setString(3, Instant.now().toString());
            return ps.executeUpdate() == 1;
        }
    }

    /** 动作处理失败时回滚 event_id 占位，允许发起方更正后重投。 */
    public void deleteCallbackEvent(String eventId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM callback_events WHERE event_id = ?")) {
            ps.setString(1, eventId);
            ps.executeUpdate();
        }
    }

    /** 改判未显式回传依据时，从结论记录取原判依据，保证留痕非空。 */
    public String basisOfVerdict(String verdictId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT rule_ids, report_evidence FROM verdicts WHERE verdict_id = ?")) {
            ps.setString(1, verdictId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return "";
                }
                String rules = rs.getString(1) == null ? "" : rs.getString(1);
                String evidence = rs.getString(2) == null ? "" : rs.getString(2);
                return (rules + "|" + evidence).replaceAll("\\|+$", "");
            }
        }
    }

    public String batchIdOfVerdict(String verdictId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT batch_id FROM verdicts WHERE verdict_id = ?")) {
            ps.setString(1, verdictId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** 取结论绑定的检查号；无检查号的脏行返回空串，不进入台账写回。 */
    public String examNoOfVerdict(String verdictId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT exam_no FROM verdicts WHERE verdict_id = ?")) {
            ps.setString(1, verdictId);
            try (ResultSet rs = ps.executeQuery()) {
                String examNo = rs.next() ? rs.getString(1) : null;
                return examNo == null ? "" : examNo;
            }
        }
    }

    public int countCallbackEvents() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM callback_events")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    public int plannedCountOf(String batchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT planned_count FROM batches WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("批次不存在：" + batchId);
                }
                return rs.getInt(1);
            }
        }
    }

    public boolean batchExists(String batchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM batches WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int countBatches() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM batches")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    public String receiptNoOf(String idemKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT receipt_no FROM writeback_receipts WHERE idempotency_key = ?")) {
            ps.setString(1, idemKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public boolean hasReceipt(String idemKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM writeback_receipts WHERE idempotency_key = ?")) {
            ps.setString(1, idemKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public void insertReceipt(String receiptId, String batchId, String examNo, String idemKey,
                              String receiptNo, String verdict) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO writeback_receipts "
                        + "(receipt_id, batch_id, exam_no, idempotency_key, receipt_no, verdict, written_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, receiptId);
            ps.setString(2, batchId);
            ps.setString(3, examNo);
            ps.setString(4, idemKey);
            ps.setString(5, receiptNo);
            ps.setString(6, verdict);
            ps.setString(7, Instant.now().toString());
            ps.executeUpdate();
        }
    }

    /** 写回失败落「待补偿」；同幂等键已在队中则只更新原因与下次重投时间。 */
    public void enqueueCompensation(String idemKey, String batchId, String examNo, String payload,
                                    String errorCode, String reason, int retryCount,
                                    String nextAttemptAt) throws SQLException {
        String now = Instant.now().toString();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO compensation_queue "
                        + "(idem_key, batch_id, exam_no, payload, error_code, reason, retry_count, "
                        + "next_attempt_at, state, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING_COMPENSATION', ?) "
                        + "ON CONFLICT(idem_key) DO UPDATE SET error_code=excluded.error_code, "
                        + "reason=excluded.reason, retry_count=excluded.retry_count, "
                        + "next_attempt_at=excluded.next_attempt_at, "
                        + "state='PENDING_COMPENSATION', updated_at=excluded.updated_at")) {
            ps.setString(1, idemKey);
            ps.setString(2, batchId);
            ps.setString(3, examNo);
            ps.setString(4, payload);
            ps.setString(5, errorCode);
            ps.setString(6, reason);
            ps.setInt(7, retryCount);
            ps.setString(8, nextAttemptAt);
            ps.setString(9, now);
            ps.executeUpdate();
        }
    }

    public void updateCompensation(String idemKey, String errorCode, String reason, int retryCount,
                                   String nextAttemptAt, String state) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE compensation_queue SET error_code=?, reason=?, retry_count=?, "
                        + "next_attempt_at=?, state=?, updated_at=? WHERE idem_key=?")) {
            ps.setString(1, errorCode);
            ps.setString(2, reason);
            ps.setInt(3, retryCount);
            ps.setString(4, nextAttemptAt);
            ps.setString(5, state);
            ps.setString(6, Instant.now().toString());
            ps.setString(7, idemKey);
            ps.executeUpdate();
        }
    }

    public List<CompensationItem> pendingCompensation(String nowIso) throws SQLException {
        return compensationQuery("SELECT idem_key, batch_id, exam_no, payload, error_code, reason, "
                + "retry_count, next_attempt_at, state FROM compensation_queue "
                + "WHERE state = 'PENDING_COMPENSATION' AND next_attempt_at <= ? ORDER BY queue_id",
                ps -> ps.setString(1, nowIso));
    }

    public List<CompensationItem> allCompensation() throws SQLException {
        return compensationQuery("SELECT idem_key, batch_id, exam_no, payload, error_code, reason, "
                + "retry_count, next_attempt_at, state FROM compensation_queue ORDER BY queue_id", null);
    }

    public int countPendingCompensation() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM compensation_queue WHERE state = 'PENDING_COMPENSATION'")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    public int countPendingCompensationForBatch(String batchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM compensation_queue "
                        + "WHERE batch_id = ? AND state = 'PENDING_COMPENSATION'")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public int totalRetriesOf(String batchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COALESCE(SUM(retry_count), 0) FROM compensation_queue WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public void clearCompensationQueue() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("DELETE FROM compensation_queue");
        }
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private List<CompensationItem> compensationQuery(String sql, StatementBinder bind)
            throws SQLException {
        List<CompensationItem> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (bind != null) {
                bind.bind(ps);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(new CompensationItem(rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getString(6), rs.getInt(7),
                            rs.getString(8), rs.getString(9)));
                }
            }
        }
        return items;
    }

    public int schemaVersion() throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(version), 0) FROM schema_version")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    public void createBatch(String batchId, String modelName, String modelVersion, int plannedCount)
            throws SQLException {
        String now = Instant.now().toString();
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO batches (batch_id, model_name, model_version, planned_count, state, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, batchId);
            ps.setString(2, modelName);
            ps.setString(3, modelVersion);
            ps.setInt(4, plannedCount);
            ps.setString(5, BatchState.PENDING_FETCH.name());
            ps.setString(6, now);
            ps.setString(7, now);
            ps.executeUpdate();
        }
    }

    public BatchState stateOf(String batchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT state FROM batches WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("批次不存在：" + batchId);
                }
                return BatchState.valueOf(rs.getString(1));
            }
        }
    }

    public void setState(String batchId, BatchState state) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE batches SET state = ?, updated_at = ? WHERE batch_id = ?")) {
            ps.setString(1, state.name());
            ps.setString(2, Instant.now().toString());
            ps.setString(3, batchId);
            ps.executeUpdate();
        }
    }

    public void saveExam(String batchId, String examNo, String studyUidHash, String accessionNo, BatchState state)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR REPLACE INTO exams (batch_id, exam_no, study_uid_hash, accession_no, state) "
                        + "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, batchId);
            ps.setString(2, examNo);
            ps.setString(3, studyUidHash);
            ps.setString(4, accessionNo);
            ps.setString(5, state.name());
            ps.executeUpdate();
        }
    }

    public void saveVerdict(String verdictId, String batchId, String examNo, String overall,
                            String ruleIds, String reportEvidence, String aiEvidence, BatchState state)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR REPLACE INTO verdicts (verdict_id, batch_id, exam_no, overall, rule_ids, "
                        + "report_evidence, ai_evidence, state, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, verdictId);
            ps.setString(2, batchId);
            ps.setString(3, examNo);
            ps.setString(4, overall);
            ps.setString(5, ruleIds);
            ps.setString(6, reportEvidence);
            ps.setString(7, aiEvidence);
            ps.setString(8, state.name());
            ps.setString(9, Instant.now().toString());
            ps.executeUpdate();
        }
    }

    public int countVerdicts(String batchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM verdicts WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public void writeAudit(String batchId, BatchState from, BatchState to, boolean accepted,
                           String actor, String note) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO state_audit (batch_id, from_state, to_state, accepted, actor, note, at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, batchId);
            ps.setString(2, from == null ? null : from.name());
            ps.setString(3, to == null ? null : to.name());
            ps.setInt(4, accepted ? 1 : 0);
            ps.setString(5, actor);
            ps.setString(6, note);
            ps.setString(7, Instant.now().toString());
            ps.executeUpdate();
        }
    }

    public List<String> auditOf(String batchId) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT from_state, to_state, accepted, actor, note FROM state_audit "
                        + "WHERE batch_id = ? ORDER BY audit_id")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(rs.getString(1) + "->" + rs.getString(2)
                            + " accepted=" + rs.getBoolean(3)
                            + " actor=" + rs.getString(4)
                            + (rs.getString(5) == null ? "" : " note=" + rs.getString(5)));
                }
            }
        }
        return rows;
    }

    @Override
    public void close() throws SQLException {
        conn.close();
    }
}

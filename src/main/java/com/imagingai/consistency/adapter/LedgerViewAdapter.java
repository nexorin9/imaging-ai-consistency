package com.imagingai.consistency.adapter;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 院内 AI 模型评估台账 JDBC 只读视图适配器。
 *
 * <p>用途：按批次与模型版本查既有评估（避免重复写回）。连接串显式设置只读模式，
 * 连接建立后调用 setReadOnly(true)，代码层只提供 SELECT 查询、不提供任何写方法。
 * 连不上 / 权限不足 / 字段改名分别抛独立错误码，绝不静默返回空集。</p>
 */
public final class LedgerViewAdapter implements FetchAdapter<LedgerViewRow> {

    private static final String SELECT_SQL =
            "SELECT batch_id, model_version, exam_no, verdict, receipt_no "
                    + "FROM model_evaluation_view WHERE batch_id = ? AND model_version = ?";

    private final LedgerViewConfig config;
    private final SqlConnector connector;

    /** 测试可注入本地 JDBC 替身连接工厂；生产默认 DriverManager。 */
    @FunctionalInterface
    public interface SqlConnector {
        Connection connect(String dsn, String user, String password) throws SQLException;
    }

    public LedgerViewAdapter(LedgerViewConfig config) {
        this(config, DriverManager::getConnection);
    }

    public LedgerViewAdapter(LedgerViewConfig config, SqlConnector connector) {
        this.config = config;
        this.connector = connector;
    }

    /** 把连接串显式改成只读模式；已带只读参数则原样保留。 */
    public static String readOnlyDsn(String dsn) {
        String lower = dsn.toLowerCase(Locale.ROOT);
        if (lower.startsWith("jdbc:sqlite:")) {
            if (lower.contains("mode=ro")) {
                return dsn;
            }
            String rest = dsn.substring("jdbc:sqlite:".length());
            if (!rest.startsWith("file:")) {
                rest = "file:" + rest.replace('\\', '/');
            }
            return "jdbc:sqlite:" + rest + (rest.contains("?") ? "&" : "?") + "mode=ro";
        }
        if (lower.contains("readonly=true") || lower.contains("read_only=true")) {
            return dsn;
        }
        return dsn + (dsn.contains("?") ? "&" : "?") + "readOnly=true";
    }

    @Override
    public FetchResult<LedgerViewRow> fetch(FetchQuery query) throws FetchException {
        String batchId = required(query, "batch_id");
        String modelVersion = required(query, "model_version");
        String dsn = readOnlyDsn(config.dsn());
        try (Connection conn = connector.connect(dsn, config.user(), config.password())) {
            if (!isDsnReadOnly(dsn)) {
                conn.setReadOnly(true);
            }
            try (PreparedStatement ps = conn.prepareStatement(SELECT_SQL)) {
                ps.setString(1, batchId);
                ps.setString(2, modelVersion);
                try (ResultSet rs = ps.executeQuery()) {
                    List<LedgerViewRow> rows = new ArrayList<>();
                    while (rs.next()) {
                        rows.add(new LedgerViewRow(
                                rs.getString("batch_id"),
                                rs.getString("model_version"),
                                rs.getString("exam_no"),
                                rs.getString("verdict"),
                                rs.getString("receipt_no")));
                    }
                    return new FetchResult<>(rows, List.of(), List.of(), "ledger-view", null);
                }
            }
        } catch (SQLException e) {
            throw classify(e);
        }
    }

    private static boolean isDsnReadOnly(String dsn) {
        String lower = dsn.toLowerCase(Locale.ROOT);
        return lower.contains("mode=ro") || lower.contains("readonly=true") || lower.contains("read_only=true");
    }

    private static String required(FetchQuery query, String key) throws FetchException {
        String value = query.options().get(key);
        if (value == null || value.isBlank()) {
            throw new FetchException("LEDGER_VIEW_BAD_QUERY", "台账视图查询缺少必需参数：" + key);
        }
        return value;
    }

    private static FetchException classify(SQLException e) {
        String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
        String sqlState = e.getSQLState() == null ? "" : e.getSQLState();
        if (msg.contains("no such column") || msg.contains("unknown column")
                || msg.contains("column not found") || "42S22".equals(sqlState)) {
            return new FetchException("LEDGER_VIEW_SCHEMA_CHANGED",
                    "台账视图字段改名或缺失，拒绝返回空集：" + e.getMessage(), e);
        }
        if (msg.contains("access denied") || msg.contains("permission denied")
                || msg.contains("not authorized") || msg.contains("authorization")
                || "28000".equals(sqlState) || "42000".equals(sqlState)) {
            return new FetchException("LEDGER_VIEW_PERMISSION_DENIED",
                    "台账只读视图权限不足：" + e.getMessage(), e);
        }
        return new FetchException("LEDGER_VIEW_UNAVAILABLE",
                "台账只读视图不可用：" + e.getMessage(), e);
    }
}

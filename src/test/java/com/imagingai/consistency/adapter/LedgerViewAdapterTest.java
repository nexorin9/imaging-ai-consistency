package com.imagingai.consistency.adapter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 台账 JDBC 只读视图适配器：本地替身 JDBC 源上成功 + 连不上 / 权限不足 / 字段改名四类断言。 */
class LedgerViewAdapterTest {

    @TempDir
    Path temp;

    @Test
    void successPathQueriesExistingEvaluationsAndDsnIsReadOnly() throws Exception {
        Path db = createDb("CREATE TABLE model_evaluation_view ("
                + "batch_id TEXT, model_version TEXT, exam_no TEXT, verdict TEXT, receipt_no TEXT)");
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = conn.createStatement()) {
            st.executeUpdate("INSERT INTO model_evaluation_view VALUES "
                    + "('B-1','v3.2','EXAM-0001','CONSISTENT','RC-1001')");
            st.executeUpdate("INSERT INTO model_evaluation_view VALUES "
                    + "('B-1','v3.2','EXAM-0002','PARTIAL','RC-1002')");
            st.executeUpdate("INSERT INTO model_evaluation_view VALUES "
                    + "('B-2','v3.2','EXAM-0003','CONSISTENT','RC-1003')");
        }
        String dsn = LedgerViewAdapter.readOnlyDsn("jdbc:sqlite:" + db);
        assertTrue(dsn.contains("mode=ro"));
        LedgerViewConfig cfg = new LedgerViewConfig("jdbc:sqlite:" + db, "reader", "unused");
        FetchResult<LedgerViewRow> result = new LedgerViewAdapter(cfg).fetch(new FetchQuery(
                "B-1", null, Map.of("batch_id", "B-1", "model_version", "v3.2")));
        assertEquals(2, result.records().size());
        assertEquals("EXAM-0001", result.records().get(0).examNo());
        assertEquals("RC-1001", result.records().get(0).receiptNo());
        assertEquals("ledger-view", result.sourceLabel());
        assertTrue(Arrays.stream(LedgerViewAdapter.class.getDeclaredMethods())
                .map(Method::getName)
                .noneMatch(n -> n.toLowerCase().startsWith("insert")
                        || n.toLowerCase().startsWith("update")
                        || n.toLowerCase().startsWith("delete")
                        || n.toLowerCase().startsWith("write")));
    }

    @Test
    void unreachableFailsWithDedicatedCodeNotEmptySet() throws Exception {
        Path missing = temp.resolve("no-such-dir").resolve("absent.db");
        LedgerViewConfig cfg = new LedgerViewConfig("jdbc:sqlite:" + missing, "reader", "unused");
        FetchException ex = assertThrows(FetchException.class,
                () -> new LedgerViewAdapter(cfg).fetch(new FetchQuery(
                        "B-1", null, Map.of("batch_id", "B-1", "model_version", "v3.2"))));
        assertEquals("LEDGER_VIEW_UNAVAILABLE", ex.errorCode());
    }

    @Test
    void permissionDeniedFailsWithDedicatedCode() throws Exception {
        LedgerViewConfig cfg = new LedgerViewConfig("jdbc:sqlite:file:mem?mode=ro", "reader", "bad");
        LedgerViewAdapter adapter = new LedgerViewAdapter(cfg,
                (dsn, user, pwd) -> { throw new SQLException("access denied for user 'reader'"); });
        FetchException ex = assertThrows(FetchException.class,
                () -> adapter.fetch(new FetchQuery("B-1", null,
                        Map.of("batch_id", "B-1", "model_version", "v3.2"))));
        assertEquals("LEDGER_VIEW_PERMISSION_DENIED", ex.errorCode());
    }

    @Test
    void renamedColumnFailsWithSchemaChangedCode() throws Exception {
        Path db = createDb("CREATE TABLE model_evaluation_view ("
                + "batch_id TEXT, model_version TEXT, exam_no TEXT, verdict TEXT, receipt_code TEXT)");
        LedgerViewConfig cfg = new LedgerViewConfig("jdbc:sqlite:" + db, "reader", "unused");
        FetchException ex = assertThrows(FetchException.class,
                () -> new LedgerViewAdapter(cfg).fetch(new FetchQuery(
                        "B-1", null, Map.of("batch_id", "B-1", "model_version", "v3.2"))));
        assertEquals("LEDGER_VIEW_SCHEMA_CHANGED", ex.errorCode());
        assertTrue(ex.getMessage().contains("拒绝返回空集"));
    }

    @Test
    void configRequiresAllEnvVariables() {
        assertThrows(IllegalStateException.class, () -> LedgerViewConfig.fromEnv(key -> null));
        LedgerViewConfig cfg = LedgerViewConfig.fromEnv(Map.of(
                "CF_LEDGER_DSN", "jdbc:sqlite:file:ledger.db?mode=ro",
                "CF_LEDGER_USER", "reader",
                "CF_LEDGER_PASSWORD", "secret")::get);
        assertTrue(cfg.dsn().contains("mode=ro"));
    }

    private Path createDb(String ddl) throws Exception {
        Path db = temp.resolve("ledger-" + System.nanoTime() + ".db");
        Files.createFile(db);
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + db);
             Statement st = conn.createStatement()) {
            st.executeUpdate(ddl);
        }
        return db;
    }
}

package com.imagingai.consistency.attrtree;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 标识可逆重映射 —— 评估表与台账只落内部检查号，原始 StudyInstanceUID 走可逆映射表。
 *
 * <p>源产品机制对照（spec.md §12）：dcm4che AttributesCoercion.remapUID(String uid)，
 * NONE 档「不改写」是默认。本轮改写为院内口径：默认档不改写；仅在产物导出时按需启用重映射，
 * 映射表落 SQLite（与 state.db 同库、独立表 uid_map），<b>不进导出的评估表</b>。</p>
 *
 * <p>内部检查号取原始 UID 的 SHA-256 前 16 位（稳定、可逆查表、不含患者信息）；
 * 同一 UID 反复映射得同一内部号；不同 UID 不得映射到同一内部号（冲突抛错）。</p>
 */
public final class UidRemapper implements AutoCloseable {

    /** 档位。 */
    public enum Mode {
        /** 默认：不改写，remap 直接返回原值（对齐源 NONE 档）。 */
        NONE,
        /** 导出侧：按需启用，UID → 内部检查号。 */
        REMAP
    }

    private final Connection conn;
    private final Mode mode;
    private final boolean enabled;

    public UidRemapper(String jdbcUrl, Mode mode, boolean enabled) throws SQLException {
        this.conn = DriverManager.getConnection(jdbcUrl);
        this.mode = mode == null ? Mode.NONE : mode;
        this.enabled = enabled;
        initSchema();
    }

    /** 默认 NONE 档、未启用（对齐源默认不改写）。 */
    public UidRemapper(String jdbcUrl) throws SQLException {
        this(jdbcUrl, Mode.NONE, false);
    }

    private void initSchema() throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS uid_map ("
                    + "internal_no TEXT PRIMARY KEY, "
                    + "original_uid TEXT NOT NULL UNIQUE, "
                    + "created_at TEXT NOT NULL DEFAULT (datetime('now')))");
        }
    }

    /**
     * 把原始 UID 映射成内部检查号。
     * NONE 档或未启用导出重映射时返回原值（不改写，且不留映射表）。
     */
    public String remap(String originalUid) {
        if (mode == Mode.NONE || !enabled) {
            return originalUid;
        }
        if (originalUid == null || originalUid.isBlank()) {
            return originalUid;
        }
        String internal = internalNo(originalUid);
        try {
            // 查已有映射
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT original_uid FROM uid_map WHERE internal_no = ?")) {
                ps.setString(1, internal);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String existing = rs.getString(1);
                        if (!existing.equals(originalUid)) {
                            throw new IllegalStateException("UID 映射冲突: 内部号 " + internal
                                    + " 已绑定另一 UID（" + existing + " ≠ " + originalUid + "）");
                        }
                        return internal;
                    }
                }
            }
            // 新映射：同 UID 反复来，先按 original_uid 再查一次（并发/重复场景）
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT internal_no FROM uid_map WHERE original_uid = ?")) {
                ps.setString(1, originalUid);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return rs.getString(1);
                    }
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO uid_map(internal_no, original_uid) VALUES(?, ?)")) {
                ps.setString(1, internal);
                ps.setString(2, originalUid);
                ps.executeUpdate();
            }
            return internal;
        } catch (SQLException e) {
            throw new IllegalStateException("UID 映射表写入失败: " + e.getMessage(), e);
        }
    }

    /** 反查：内部检查号 → 原始 UID；查不到返回 null。 */
    public String reverse(String internalNo) {
        if (internalNo == null) {
            return null;
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT original_uid FROM uid_map WHERE internal_no = ?")) {
            ps.setString(1, internalNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("UID 反查失败: " + e.getMessage(), e);
        }
    }

    /** 映射表条目数。 */
    public int size() {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM uid_map")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            throw new IllegalStateException("UID 映射表计数失败: " + e.getMessage(), e);
        }
    }

    /**
     * 导出侧过滤：扫描评估表 / 台账写回请求体，确保不出现原始 UID（按字段名与取值双向扫描）。
     * 返回 residuals（残留字段/值描述），空列表表示干净。
     */
    public List<String> scanExportForUid(String jsonLike, Set<String> originalUids) {
        List<String> residuals = new ArrayList<>();
        if (jsonLike == null) {
            return residuals;
        }
        String lower = jsonLike.toLowerCase(Locale.ROOT);
        // 字段名扫描：原始 UID 字段名不应出现在产物
        for (String field : List.of("studyinstanceuid", "seriesinstanceuid", "sopinstanceuid")) {
            if (lower.contains(field)) {
                residuals.add("FIELD:" + field);
            }
        }
        // 取值扫描：任一原始 UID 值不应出现在产物
        for (String uid : originalUids) {
            if (uid != null && jsonLike.contains(uid)) {
                residuals.add("VALUE:" + uid);
            }
        }
        return residuals;
    }

    /** 内部检查号 = 原始 UID 的 SHA-256 前 16 位十六进制。 */
    public static String internalNo(String originalUid) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(originalUid.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", digest[i] & 0xff));
            }
            return "EXAM-" + sb;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    @Override
    public void close() throws Exception {
        conn.close();
    }

    /** 供测试注入冲突：强制占用某内部号指向别的 UID。 */
    void forceBind(String internalNo, String otherUid) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO uid_map(internal_no, original_uid) VALUES(?, ?)")) {
            ps.setString(1, internalNo);
            ps.setString(2, otherUid);
            ps.executeUpdate();
        }
    }
}

package com.imagingai.consistency.attrtree;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 标识重映射三组断言：往返恒等 / 冲突拒绝 / 导出体不含原始 UID。 */
class UidRemapperTest {

    private static final String UID_A = "1.2.826.0.1.3680043.8.498.111";
    private static final String UID_B = "1.2.826.0.1.3680043.8.498.222";

    @Test
    void NONE档默认不改写() throws Exception {
        try (UidRemapper r = new UidRemapper("jdbc:sqlite::memory:")) {
            assertEquals(UID_A, r.remap(UID_A), "NONE 档 remap 直接返回原值（对齐源 NONE 档）");
            assertEquals(0, r.size(), "NONE 档不留映射表条目");
        }
    }

    @Test
    void 往返恒等与同UID反复映射一致() throws Exception {
        try (UidRemapper r = new UidRemapper("jdbc:sqlite::memory:", UidRemapper.Mode.REMAP, true)) {
            String internal = r.remap(UID_A);
            assertTrue(internal.startsWith("EXAM-"));
            assertEquals(internal, r.remap(UID_A), "同 UID 反复映射得同一内部号");
            assertEquals(UID_A, r.reverse(internal), "内部号 → UID → 内部号 恒等");
            assertEquals(internal, r.remap(r.reverse(internal)));

            String internalB = r.remap(UID_B);
            assertTrue(!internal.equals(internalB), "不同 UID 映射不同内部号");
            assertEquals(2, r.size());
        }
    }

    @Test
    void 冲突拒绝() throws Exception {
        try (UidRemapper r = new UidRemapper("jdbc:sqlite::memory:", UidRemapper.Mode.REMAP, true)) {
            String internalOfA = UidRemapper.internalNo(UID_A);
            r.forceBind(internalOfA, UID_B); // 该内部号已被另一个 UID 占用
            IllegalStateException ex = assertThrows(IllegalStateException.class, () -> r.remap(UID_A));
            assertTrue(ex.getMessage().contains("冲突"), "冲突应抛错: " + ex.getMessage());
        }
    }

    @Test
    void 导出体不含原始UID() throws Exception {
        try (UidRemapper r = new UidRemapper("jdbc:sqlite::memory:", UidRemapper.Mode.REMAP, true)) {
            String internal = r.remap(UID_A);
            // 干净的导出体：只有内部检查号
            String clean = "{\"exam_no\":\"" + internal + "\",\"verdict\":\"一致\"}";
            List<String> residualClean = r.scanExportForUid(clean, Set.of(UID_A, UID_B));
            assertEquals(List.of(), residualClean, "干净的导出体无残留");

            // 字段名残留：含 StudyInstanceUID 字段
            String withField = "{\"StudyInstanceUID\":\"" + internal + "\"}";
            assertTrue(r.scanExportForUid(withField, Set.of()).stream().anyMatch(s -> s.startsWith("FIELD:")),
                    "原始 UID 字段名应被识别");

            // 取值残留：正文里混进了原始 UID
            String withValue = "{\"exam_no\":\"" + internal + "\",\"basis\":\"来自 " + UID_A + " 的检查\"}";
            assertTrue(r.scanExportForUid(withValue, Set.of(UID_A)).stream().anyMatch(s -> s.startsWith("VALUE:")),
                    "原始 UID 取值应被识别");
        }
    }

    @Test
    void 内部号稳定可复现() {
        String a = UidRemapper.internalNo(UID_A);
        String b = UidRemapper.internalNo(UID_A);
        assertNotNull(a);
        assertEquals(a, b, "同 UID 的 SHA-256 内部号稳定可复现");
        assertTrue(!a.contains("."), "内部检查号不含 UID 的点分结构（不含患者信息）");
    }
}

package com.imagingai.consistency.state;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 状态库 schema 与批次状态机：六态正常路径 + 三条非法跃迁 + 迁移幂等 + 部分失败态。 */
class StateMachineTest {

    @TempDir
    Path temp;

    @Test
    void sixStateNormalPathAdvancesAndWritesAudit() throws Exception {
        try (StateStore store = new StateStore(url("six.db"))) {
            store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 120);
            BatchStateMachine machine = new BatchStateMachine(store);
            assertEquals(BatchState.PENDING_FETCH, machine.stateOf("B-1"));

            machine.advance("B-1", BatchState.FETCHED, "取数适配层", "取回 120 例");
            machine.advance("B-1", BatchState.DRAFT, "对拍内核", "生成草稿");
            machine.advance("B-1", BatchState.PENDING_REVIEW, "评估卡", "群内待人工确认");
            machine.advance("B-1", BatchState.CONFIRMED, "放射科医师", "逐条确认");
            machine.advance("B-1", BatchState.WRITTEN_BACK, "台账写回", "回执号 RC-9001");

            assertEquals(BatchState.WRITTEN_BACK, machine.stateOf("B-1"));
            assertEquals(5, machine.auditOf("B-1").size());
            assertTrue(machine.auditOf("B-1").get(4).contains("accepted=true"));
            assertEquals(StateStore.CURRENT_VERSION, store.schemaVersion());
            assertTrue(StateStore.CURRENT_VERSION >= 3);
        }
    }

    @Test
    void threeIllegalTransitionsAreRejectedAndStateUnchanged() throws Exception {
        try (StateStore store = new StateStore(url("illegal.db"))) {
            store.createBatch("B-2", "CT 肺结节 AI", "v3.2", 60);
            BatchStateMachine machine = new BatchStateMachine(store);

            assertThrows(IllegalStateException.class,
                    () -> machine.advance("B-2", BatchState.WRITTEN_BACK, "脚本", "跳过人工闸门"));
            assertEquals(BatchState.PENDING_FETCH, machine.stateOf("B-2"));

            machine.advance("B-2", BatchState.FETCHED, "取数适配层", "取回");
            assertThrows(IllegalStateException.class,
                    () -> machine.advance("B-2", BatchState.CONFIRMED, "脚本", "跳过草稿与确认"));
            assertEquals(BatchState.FETCHED, machine.stateOf("B-2"));

            machine.advance("B-2", BatchState.DRAFT, "对拍内核", "草稿");
            assertThrows(IllegalStateException.class,
                    () -> machine.advance("B-2", BatchState.WRITTEN_BACK, "脚本", "未确认即写回"));
            assertEquals(BatchState.DRAFT, machine.stateOf("B-2"));

            assertEquals(3, machine.auditOf("B-2").stream().filter(s -> s.contains("accepted=false")).count());
        }
    }

    @Test
    void migrationIsIdempotentAndVersionMonotonic() throws Exception {
        String url = url("migrate.db");
        try (StateStore store = new StateStore(url)) {
            assertEquals(StateStore.CURRENT_VERSION, store.schemaVersion());
            assertEquals(StateStore.CURRENT_VERSION, store.migrate());
            assertEquals(StateStore.CURRENT_VERSION, store.migrate());
            assertEquals(StateStore.CURRENT_VERSION, store.schemaVersion());
        }
        try (StateStore reopened = new StateStore(url)) {
            assertEquals(StateStore.CURRENT_VERSION, reopened.schemaVersion());
            assertEquals(StateStore.CURRENT_VERSION, reopened.migrate());
        }
    }

    @Test
    void partialFailureRetainsObtainedVerdictsAndListsMissingSeparately() throws Exception {
        try (StateStore store = new StateStore(url("partial.db"))) {
            store.createBatch("B-3", "CT 肺结节 AI", "v3.2", 10);
            store.saveVerdict("V-1", "B-3", "EXAM-0001", "CONSISTENT",
                    "R5|R6|R7", "右下肺", "右下肺野", BatchState.DRAFT);
            BatchStateMachine machine = new BatchStateMachine(store);
            machine.markPartiallyReady("B-3", List.of("EXAM-0001"),
                    List.of("EXAM-0002", "EXAM-0003"), "取数适配层");
            assertEquals(BatchState.PARTIALLY_READY, machine.stateOf("B-3"));
            assertEquals(1, store.countVerdicts("B-3"));
            String audit = String.join("\n", machine.auditOf("B-3"));
            assertTrue(audit.contains("EXAM-0002"));
            assertTrue(audit.contains("EXAM-0003"));
            assertTrue(audit.contains("不静默补齐"));
        }
    }

    private String url(String file) {
        return "jdbc:sqlite:" + temp.resolve(file);
    }
}

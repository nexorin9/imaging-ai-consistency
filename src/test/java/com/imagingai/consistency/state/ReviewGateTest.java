package com.imagingai.consistency.state;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 人工确认 / 改判闸门：未确认写回被拒、确认后可写回、改判留痕、撤回留痕与批量确认。 */
class ReviewGateTest {

    @TempDir
    Path temp;

    @Test
    void unconfirmedWriteBackIsRejectedWithoutOutboundCall() throws Exception {
        try (StateStore store = new StateStore(url("gate.db"))) {
            store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 10);
            store.saveVerdict("V-1", "B-1", "EXAM-0001", "CONSISTENT",
                    "R5|R6|R7", "右下肺", "右下肺野", BatchState.DRAFT);
            ReviewGate gate = new ReviewGate(store);
            List<String> outbound = new ArrayList<>();
            assertThrows(IllegalStateException.class,
                    () -> gate.reviewAndWriteBack("V-1", outbound::add));
            assertTrue(outbound.isEmpty());
            assertEquals("DRAFT", store.reviewStatusOf("V-1"));
            assertTrue(gate.canWriteBack("V-1") == false);
        }
    }

    @Test
    void confirmedVerdictCanWriteBack() throws Exception {
        try (StateStore store = new StateStore(url("confirm.db"))) {
            store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 10);
            store.saveVerdict("V-1", "B-1", "EXAM-0001", "CONSISTENT",
                    "R5|R6|R7", "右下肺", "右下肺野", BatchState.DRAFT);
            ReviewGate gate = new ReviewGate(store);
            gate.confirm("V-1", "放射科医师-张");
            List<String> outbound = new ArrayList<>();
            gate.reviewAndWriteBack("V-1", outbound::add);
            assertEquals(List.of("V-1"), outbound);
            assertEquals("CONFIRMED", store.reviewStatusOf("V-1"));
        }
    }

    @Test
    void amendmentPreservesOriginalVerdictAndBasis() throws Exception {
        try (StateStore store = new StateStore(url("amend.db"))) {
            store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 10);
            store.saveVerdict("V-1", "B-1", "EXAM-0001", "INCONSISTENT",
                    "R6", "右下肺 8mm", "右下肺野 8.2mm", BatchState.DRAFT);
            ReviewGate gate = new ReviewGate(store);
            gate.amend("V-1", "R6 尺寸差超阈", "CONSISTENT", "放射科医师-李",
                    "复核原句后确认系同一病灶，尺寸在容差内", "AMEND");
            assertEquals("CONSISTENT", store.overallOf("V-1"));
            assertEquals("AMENDED", store.reviewStatusOf("V-1"));
            assertEquals(1, store.countAmendments("V-1"));
            String row = store.amendmentsOf("V-1").get(0);
            assertTrue(row.contains("INCONSISTENT|R6 尺寸差超阈->CONSISTENT"));
            assertTrue(row.contains("放射科医师-李"));
            assertTrue(row.contains("复核原句后确认系同一病灶"));
            assertTrue(gate.canWriteBack("V-1"));
        }
    }

    @Test
    void withdrawalIsAnAmendmentAndDoesNotDeleteRecords() throws Exception {
        try (StateStore store = new StateStore(url("withdraw.db"))) {
            store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 10);
            store.saveVerdict("V-1", "B-1", "EXAM-0001", "CONSISTENT",
                    "R5|R6|R7", "右下肺", "右下肺野", BatchState.DRAFT);
            int before = store.verdictIdsOf("B-1").size();
            ReviewGate gate = new ReviewGate(store);
            gate.withdraw("V-1", "R5|R6|R7", "放射科医师-王", "原检查号绑定有误，先撤回复核");
            assertEquals(before, store.verdictIdsOf("B-1").size());
            assertEquals(1, store.countAmendments("V-1"));
            assertTrue(store.amendmentsOf("V-1").get(0).startsWith("WITHDRAW|CONSISTENT|R5|R6|R7->WITHDRAWN"));
        }
    }

    @Test
    void batchConfirmOnlyConsistentAndRejectsRejectedItems() throws Exception {
        try (StateStore store = new StateStore(url("batch.db"))) {
            store.createBatch("B-1", "CT 肺结节 AI", "v3.2", 10);
            store.saveVerdict("V-1", "B-1", "EXAM-0001", "CONSISTENT",
                    "R5|R6|R7", "右下肺", "右下肺野", BatchState.DRAFT);
            store.saveVerdict("V-2", "B-1", "EXAM-0002", "CONSISTENT",
                    "R5|R6|R7", "左上肺", "左上肺", BatchState.DRAFT);
            store.saveVerdict("V-3", "B-1", "EXAM-0003", "REJECTED",
                    "R11", "报告未提及", "", BatchState.DRAFT);
            ReviewGate gate = new ReviewGate(store);
            assertThrows(IllegalStateException.class, () -> gate.batchConfirmConsistent("B-1", "放射科医师-张"));
            assertEquals("DRAFT", store.reviewStatusOf("V-1"));
            assertEquals("DRAFT", store.reviewStatusOf("V-2"));

            store.updateOverall("V-3", "CONSISTENT");
            assertEquals(3, gate.batchConfirmConsistent("B-1", "放射科医师-张"));
            for (String id : store.verdictIdsOf("B-1")) {
                assertFalse(gate.canWriteBack(id) == false);
            }
        }
    }

    private String url(String file) {
        return "jdbc:sqlite:" + temp.resolve(file);
    }
}

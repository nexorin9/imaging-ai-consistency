package com.imagingai.consistency.binding;

import com.imagingai.consistency.attrtree.UidRemapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 三方实体绑定引擎：三个键唯一命中、优先级不回落、失败原因码、出站标识边界。 */
class BindingEngineTest {

    private static final String UID = "1.2.840.10008.5.1.4.1.1.2.20261219.1";
    private static final String ACCESSION = "ACC-20261219-001";
    private static final String EXAM = "EXAM-LOCAL-001";
    private static final String DATE = "2026-12-19";
    private static final String DEPT = "放射科";

    private final BindingEngine engine = new BindingEngine();

    @Test
    void 绑定键优先级表明确可用条件() {
        assertEquals(3, BindingKey.values().length);
        assertEquals(List.of(BindingKey.STUDY_UID, BindingKey.ACCESSION_DATE, BindingKey.LOCAL_EXAM),
                List.of(BindingKey.values()));
        for (BindingKey key : BindingKey.values()) {
            assertTrue(key.applicable() != null && !key.applicable().isBlank(),
                    key + " 应写明适用条件");
        }
        assertEquals(1, BindingKey.STUDY_UID.priority());
        assertEquals(3, BindingKey.LOCAL_EXAM.priority());
    }

    @Test
    void StudyInstanceUID唯一命中成功并带两侧来源() {
        EntityRef pacs = EntityRef.pacs("PACS-1", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris = EntityRef.ris("RIS-1", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-1", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-1");

        BindingResult r = engine.bind(pacs, List.of(ris), List.of(ai));

        assertTrue(r.bound());
        assertEquals(BindingKey.STUDY_UID, r.usedKey());
        assertEquals(EntityRef.PACS, r.pacs().side());
        assertEquals(EntityRef.RIS, r.report().side());
        assertEquals(EntityRef.VENDOR_AI, r.ai().side());
        assertEquals("RIS-1", r.report().refId());
        assertEquals("AI-1", r.ai().refId());
    }

    @Test
    void AccessionNumber加检查日期唯一命中成功() {
        EntityRef pacs = EntityRef.pacs("PACS-2", null, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris = EntityRef.ris("RIS-2", null, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-2", null, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-2");

        BindingResult r = engine.bind(pacs, List.of(ris), List.of(ai));

        assertTrue(r.bound(), r.reason());
        assertEquals(BindingKey.ACCESSION_DATE, r.usedKey());
    }

    @Test
    void 院内检查号加日期加科别唯一命中成功() {
        EntityRef pacs = EntityRef.pacs("PACS-3", null, null, EXAM, DATE, DEPT);
        EntityRef ris = EntityRef.ris("RIS-3", null, null, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-3", null, null, EXAM, DATE, DEPT, "v3.2", "LOT-3");

        BindingResult r = engine.bind(pacs, List.of(ris), List.of(ai));

        assertTrue(r.bound(), r.reason());
        assertEquals(BindingKey.LOCAL_EXAM, r.usedKey());
    }

    @Test
    void 高优先级键可用时不回落低优先级() {
        EntityRef pacs = EntityRef.pacs("PACS-4", UID, ACCESSION, EXAM, DATE, DEPT);
        // 两侧只有 AccessionNumber+日期能配上，但锚点有 UID → 不允许降档。
        EntityRef ris = EntityRef.ris("RIS-4", null, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-4", null, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-4");

        BindingResult r = engine.bind(pacs, List.of(ris), List.of(ai));

        assertFalse(r.bound());
        assertEquals("BINDING_NO_CANDIDATE", r.reasonCode());
        assertEquals(List.of(BindingKey.STUDY_UID), r.attemptedKeys(), "不得尝试低优先级键");
    }

    @Test
    void 歧义命中拒判并保留全部候选() {
        EntityRef pacs = EntityRef.pacs("PACS-5", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris1 = EntityRef.ris("RIS-5A", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris2 = EntityRef.ris("RIS-5B", UID, "ACC-OTHER", "EXAM-OTHER", DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-5", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-5");

        BindingResult r = engine.bind(pacs, List.of(ris1, ris2), List.of(ai));

        assertFalse(r.bound());
        assertEquals("BINDING_AMBIGUOUS", r.reasonCode());
        assertEquals(2, r.reportCandidates().size(), "两条候选都要列出，不能取第一条");
        assertTrue(r.reason().contains("不取第一个"));
    }

    @Test
    void 无候选与缺追溯线索都带明确原因码() {
        EntityRef pacs = EntityRef.pacs("PACS-6", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef risOther = EntityRef.ris("RIS-6", UID + ".9", ACCESSION, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-6", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-6");
        BindingResult none = engine.bind(pacs, List.of(risOther), List.of(ai));
        assertFalse(none.bound());
        assertEquals("BINDING_NO_CANDIDATE", none.reasonCode());

        EntityRef ris = EntityRef.ris("RIS-7", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef aiNoBatch = EntityRef.vendor("AI-7", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", null);
        BindingResult trace = engine.bind(pacs, List.of(ris), List.of(aiNoBatch));
        assertFalse(trace.bound());
        assertEquals("AI_TRACE_INCOMPLETE", trace.reasonCode());
    }

    @Test
    void 出站视图不携带院内跨侧标识() {
        EntityRef pacs = EntityRef.pacs("PACS-8", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ris = EntityRef.ris("RIS-8", UID, ACCESSION, EXAM, DATE, DEPT);
        EntityRef ai = EntityRef.vendor("AI-8", UID, ACCESSION, EXAM, DATE, DEPT, "v3.2", "LOT-8");
        BindingResult r = engine.bind(pacs, List.of(ris), List.of(ai));
        String json = r.outbound().toJson();

        assertEquals(UidRemapper.internalNo(UID), r.outbound().internalExamNo());
        assertTrue(json.contains("\"v3.2\"") && json.contains("\"LOT-8\""));
        for (String internalOnly : List.of(UID, ACCESSION, EXAM, DEPT, "PACS-8", "RIS-8", "AI-8")) {
            assertFalse(json.contains(internalOnly), "出站视图不应含院内标识: " + internalOnly);
        }
        for (String field : List.of("studyInstanceUid", "accessionNo", "examNo", "department")) {
            assertFalse(json.contains(field), "出站视图不应含院内标识字段: " + field);
        }
        assertFalse(json.toLowerCase().contains("studyinstanceuid"), "原始 UID 字段名不应出现在出站视图");
    }
}

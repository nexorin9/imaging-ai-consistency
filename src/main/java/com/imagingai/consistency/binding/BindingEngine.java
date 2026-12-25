package com.imagingai.consistency.binding;

import java.util.ArrayList;
import java.util.List;

/**
 * 三方实体绑定引擎：PACS 检查 ↔ RIS 报告 ↔ 厂商 AI 标注。
 *
 * <p>以 PACS 检查为权威锚点，按 {@link BindingKey} 的优先级选<b>一个</b>键；
 * 高优先级键在锚点侧可用时不回落低优先级。两侧候选必须各为 1 才成功，
 * 0 个候选与多个候选都判失败并带原因码，绝不取第一个、不做模糊硬配。</p>
 */
public final class BindingEngine {

    public BindingResult bind(EntityRef pacs, List<EntityRef> reports, List<EntityRef> annotations) {
        if (pacs == null) {
            return BindingResult.failure("BINDING_ANCHOR_MISSING", "缺少 PACS 权威检查锚点",
                    List.of(), List.of(), List.of());
        }
        BindingKey key = BindingKey.of(pacs);
        if (key == null) {
            return BindingResult.failure("BINDING_KEY_UNAVAILABLE",
                    "PACS 检查没有可用的绑定键（UID / AccessionNumber+日期 / 检查号+日期+科别 均缺）",
                    List.of(), List.of(), List.of());
        }

        List<BindingKey> attempted = List.of(key); // 高优先级键可用 → 不尝试下一档
        List<EntityRef> reportCandidates = matching(safe(reports), key, pacs);
        List<EntityRef> aiCandidates = matching(safe(annotations), key, pacs);

        if (reportCandidates.isEmpty() || aiCandidates.isEmpty()) {
            return BindingResult.failure("BINDING_NO_CANDIDATE",
                    "按 " + key.label() + " 未找到两侧唯一候选: RIS=" + reportCandidates.size()
                            + ", VENDOR_AI=" + aiCandidates.size(),
                    reportCandidates, aiCandidates, attempted);
        }
        if (reportCandidates.size() > 1 || aiCandidates.size() > 1) {
            return BindingResult.failure("BINDING_AMBIGUOUS",
                    "按 " + key.label() + " 命中不唯一: RIS=" + reportCandidates.size()
                            + ", VENDOR_AI=" + aiCandidates.size() + "；需人工判定，不取第一个",
                    reportCandidates, aiCandidates, attempted);
        }

        EntityRef report = reportCandidates.get(0);
        EntityRef ai = aiCandidates.get(0);
        if (!has(ai.modelVersion()) || !has(ai.deliveryBatch())) {
            return BindingResult.failure("AI_TRACE_INCOMPLETE",
                    "厂商标注缺 model_version 或 delivery_batch，无法追溯",
                    reportCandidates, aiCandidates, attempted);
        }

        String mismatch = crossSideMismatch(pacs, report, ai);
        if (mismatch != null) {
            return BindingResult.failure("BINDING_MISMATCH", mismatch,
                    reportCandidates, aiCandidates, attempted);
        }
        return BindingResult.success(key, pacs, report, ai);
    }

    private static List<EntityRef> safe(List<EntityRef> refs) {
        if (refs == null) {
            return List.of();
        }
        List<EntityRef> out = new ArrayList<>();
        for (EntityRef ref : refs) {
            if (ref != null) {
                out.add(ref);
            }
        }
        return out;
    }

    private static List<EntityRef> matching(List<EntityRef> refs, BindingKey key, EntityRef anchor) {
        List<EntityRef> out = new ArrayList<>();
        for (EntityRef ref : refs) {
            if (matches(key, anchor, ref)) {
                out.add(ref);
            }
        }
        return out;
    }

    /** 精确相等，不去重、不做包含匹配、不做模糊归一化。 */
    private static boolean matches(BindingKey key, EntityRef anchor, EntityRef ref) {
        return switch (key) {
            case STUDY_UID -> eq(anchor.studyUid(), ref.studyUid());
            case ACCESSION_DATE -> eq(anchor.accessionNo(), ref.accessionNo())
                    && eq(anchor.examDate(), ref.examDate());
            case LOCAL_EXAM -> eq(anchor.examNo(), ref.examNo())
                    && eq(anchor.examDate(), ref.examDate())
                    && eq(anchor.department(), ref.department());
        };
    }

    private static boolean eq(String a, String b) {
        return has(a) && has(b) && a.trim().equals(b.trim());
    }

    private static String crossSideMismatch(EntityRef pacs, EntityRef report, EntityRef ai) {
        String uid = commonValue(pacs.studyUid(), report.studyUid(), ai.studyUid());
        if (uid != null && !(eq(pacs.studyUid(), report.studyUid()) && eq(pacs.studyUid(), ai.studyUid()))) {
            return "StudyInstanceUID 跨侧不一致，绑定错配";
        }
        String accession = commonValue(pacs.accessionNo(), report.accessionNo(), ai.accessionNo());
        if (accession != null
                && !(eq(pacs.accessionNo(), report.accessionNo()) && eq(pacs.accessionNo(), ai.accessionNo()))) {
            return "AccessionNumber 跨侧不一致，绑定错配";
        }
        return null;
    }

    /** 仅当三侧都给出值时返回其中一个用于比较；缺值侧不参与一致性检查。 */
    private static String commonValue(String a, String b, String c) {
        return has(a) && has(b) && has(c) ? a : null;
    }

    private static boolean has(String value) {
        return value != null && !value.isBlank();
    }
}

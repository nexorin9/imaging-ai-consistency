package com.imagingai.consistency.im;

import com.imagingai.consistency.model.DimensionVerdict;
import com.imagingai.consistency.model.Verdict;

import java.util.ArrayList;
import java.util.List;

/** 卡片分歧行：AI 说什么 / 报告写什么 / 差在哪字段 / 哪次检查哪一句 / 结论类型。 */
public record DiscrepancyRow(
        String verdictId, String examNo, String verdict, String verdictClass, String icon,
        List<String> diffFields, String aiEvidence, String aiSource, Integer aiLine,
        String reportEvidence, String reportSource, Integer reportLine, String reasonCode) {

    public static DiscrepancyRow from(Verdict v) {
        List<String> fields = new ArrayList<>();
        if (v.site() == DimensionVerdict.INCONSISTENT || v.site() == DimensionVerdict.NEEDS_REVIEW) {
            fields.add("部位");
        }
        if (v.size() == DimensionVerdict.INCONSISTENT || v.size() == DimensionVerdict.NEEDS_REVIEW) {
            fields.add("尺寸");
        }
        if (v.quantity() == DimensionVerdict.INCONSISTENT || v.quantity() == DimensionVerdict.NEEDS_REVIEW) {
            fields.add("数量");
        }
        String label = v.overall().label();
        String verdictClass = switch (v.overall()) {
            case CONSISTENT -> "v-consistent";
            case PARTIAL -> "v-partial";
            case INCONSISTENT -> "v-inconsistent";
            case NEEDS_REVIEW -> "v-manual";
            case LISTED_SEPARATELY -> "v-unlisted";
            case REJECTED -> "v-rejected";
        };
        String icon = switch (v.overall()) {
            case CONSISTENT -> "ic-check-circle";
            case PARTIAL -> "ic-alert-circle";
            case INCONSISTENT -> "ic-x-circle";
            case NEEDS_REVIEW -> "ic-clipboard";
            case LISTED_SEPARATELY -> "ic-arrow-left-right";
            case REJECTED -> "ic-x-circle";
        };
        return new DiscrepancyRow(v.verdictId(), v.examNo(), label, verdictClass, icon,
                List.copyOf(fields), CardPrivacy.sanitize(v.aiEvidence()),
                v.aiSource(), v.aiLine(), CardPrivacy.sanitize(v.reportEvidence()),
                v.reportSource(), v.reportLine(), v.reasonCode());
    }
}

package com.imagingai.consistency.gold;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Map;

/**
 * 一条人工标注金标准（对齐 tests/gold/cases.json 的 snake_case 形状）。
 *
 * <p>期望值来自人工标注流程，不来自规则引擎。加载器只读、不改夹具；
 * 本类作为回归任务（GoldRegression）与夹具校验（GoldFixtureTest）的共享入口。</p>
 */
public record GoldCase(
        @JsonProperty("case_id") String caseId,
        @JsonProperty("input") Input input,
        @JsonProperty("expected_verdict") String expectedVerdict,
        @JsonProperty("expected_basis") List<String> expectedBasis,
        @JsonProperty("is_negative") boolean isNegative,
        @JsonProperty("basis") String basis,
        @JsonProperty("primary_verdict") String primaryVerdict,
        @JsonProperty("primary_basis") String primaryBasis,
        @JsonProperty("secondary_verdict") String secondaryVerdict,
        @JsonProperty("secondary_basis") String secondaryBasis,
        @JsonProperty("adjudicated_verdict") String adjudicatedVerdict,
        @JsonProperty("adjudicator") String adjudicator,
        @JsonProperty("adjudicated_at") String adjudicatedAt,
        @JsonProperty("adjudication_note") String adjudicationNote,
        @JsonProperty("labelers") Labelers labelers) {

    /** 一次对拍的输入。 */
    public record Input(
            @JsonProperty("exam_no") String examNo,
            @JsonProperty("tolerance_mm") Double toleranceMm,
            @JsonProperty("tolerance_configured") boolean toleranceConfigured,
            @JsonProperty("binding_candidates") int bindingCandidates,
            @JsonProperty("report_findings") List<Finding> reportFindings,
            @JsonProperty("ai_annotations") List<Finding> aiAnnotations) {
    }

    /** 一侧的一条 finding。 */
    public record Finding(
            @JsonProperty("siteText") String siteText,
            @JsonProperty("siteCode") String siteCode,
            @JsonProperty("sizeValue") Double sizeValue,
            @JsonProperty("sizeUnit") String sizeUnit,
            @JsonProperty("quantity") Integer quantity,
            @JsonProperty("quantityIndeterminate") boolean quantityIndeterminate,
            @JsonProperty("modelVersion") String modelVersion,
            @JsonProperty("deliveryBatch") String deliveryBatch) {
    }

    /** 标注人角色。 */
    public record Labelers(
            @JsonProperty("primary") String primary,
            @JsonProperty("secondary") String secondary,
            @JsonProperty("adjudicated") boolean adjudicated) {
    }

    /** 整份夹具。 */
    public record Fixture(
            @JsonProperty("meta") Meta meta,
            @JsonProperty("cases") List<GoldCase> cases) {
    }

    /** 夹具元信息。 */
    public record Meta(
            @JsonProperty("case_set") String caseSet,
            @JsonProperty("source") String source,
            @JsonProperty("notice") String notice,
            @JsonProperty("counts") Map<String, Object> counts) {
    }
}

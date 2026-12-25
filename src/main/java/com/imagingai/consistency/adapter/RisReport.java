package com.imagingai.consistency.adapter;

import com.imagingai.consistency.model.ReportFinding;

import java.util.List;

/** RIS 归档报告：含版本号 / 报告时间 / 结构化 findings 与缺字段登记。 */
public record RisReport(
        String accessionNo,
        String reportId,
        String modality,
        String reportTime,
        String version,
        List<ReportFinding> findings,
        List<String> missingFields) {

    public RisReport {
        findings = List.copyOf(findings);
        missingFields = List.copyOf(missingFields);
    }
}

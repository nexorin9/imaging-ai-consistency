package com.imagingai.consistency.metrics;

import java.util.List;

/** 复算报告：差异清单 + 合计行复算；差异非空即失败。 */
public record RecheckReport(int rows, String totalLine, List<RecheckDifference> differences) {

    public RecheckReport {
        differences = List.copyOf(differences);
    }

    public boolean ok() {
        return differences.isEmpty();
    }
}

package com.imagingai.consistency.state;

import java.util.List;

/** 批次六态闭环 + 三条失败分支。 */
public enum BatchState {

    PENDING_FETCH("待取数"),
    FETCHED("已取数"),
    DRAFT("已对拍（草稿）"),
    PENDING_REVIEW("待人工确认"),
    CONFIRMED("已确认 / 已改判"),
    WRITTEN_BACK("已写回（持回执号）"),
    NOT_FETCHED("未取数"),
    PARTIALLY_READY("部分就绪"),
    PENDING_COMPENSATION("待补偿");

    private final String label;

    BatchState(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 合法跃迁白名单；不在表内一律拒绝，不改数据。 */
    public List<BatchState> allowedNext() {
        return switch (this) {
            case PENDING_FETCH -> List.of(FETCHED, PARTIALLY_READY, NOT_FETCHED);
            case FETCHED -> List.of(DRAFT, PARTIALLY_READY);
            case PARTIALLY_READY -> List.of(DRAFT, NOT_FETCHED, PENDING_COMPENSATION);
            case DRAFT -> List.of(PENDING_REVIEW);
            case PENDING_REVIEW -> List.of(CONFIRMED, PENDING_COMPENSATION);
            case CONFIRMED -> List.of(WRITTEN_BACK, PENDING_COMPENSATION, PENDING_REVIEW);
            case PENDING_COMPENSATION -> List.of(WRITTEN_BACK, CONFIRMED);
            case NOT_FETCHED -> List.of(PENDING_FETCH);
            case WRITTEN_BACK -> List.of();
        };
    }

    public boolean canTransitionTo(BatchState target) {
        return allowedNext().contains(target);
    }
}

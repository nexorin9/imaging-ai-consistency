package com.imagingai.consistency.binding;

/**
 * 绑定结果对外可见的最小视图。
 *
 * <p>跨侧标识（StudyInstanceUID / AccessionNumber / 院内检查号 / 科别）只在本院内参与绑定，
 * 不出现在出站请求或产物的非必要字段里；这里只保留内部检查号与厂商可追溯线索。</p>
 */
public record OutboundBinding(String internalExamNo, String modelVersion, String deliveryBatch) {

    /** 稳定 JSON 视图：字段名与取值都不含原始跨侧标识。 */
    public String toJson() {
        return "{\"internal_exam_no\":\"" + escape(internalExamNo)
                + "\",\"model_version\":\"" + escape(modelVersion)
                + "\",\"delivery_batch\":\"" + escape(deliveryBatch) + "\"}";
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

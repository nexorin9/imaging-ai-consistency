package com.imagingai.consistency.binding;

/**
 * 参与绑定的一侧实体引用。所有标识均为院内内部字段，仅用于绑定计算，不直接进产物。
 *
 * @param side          来源侧：PACS / RIS / VENDOR_AI
 * @param refId         该侧记录号（仅用于候选清单与日志）
 * @param studyUid      StudyInstanceUID（PACS 权威）
 * @param accessionNo   AccessionNumber（RIS 报告主标识）
 * @param examNo        院内检查号
 * @param examDate      检查日期，YYYY-MM-DD
 * @param department    科别
 * @param laterality    侧别（左 / 右 / 双；仅用于候选清单展示，不参与绑定键匹配）
 * @param modelVersion  厂商 AI 模型版本（可追溯线索）
 * @param deliveryBatch 厂商标注交付批次（可追溯线索）
 */
public record EntityRef(
        String side,
        String refId,
        String studyUid,
        String accessionNo,
        String examNo,
        String examDate,
        String department,
        String laterality,
        String modelVersion,
        String deliveryBatch) {

    public static final String PACS = "PACS";
    public static final String RIS = "RIS";
    public static final String VENDOR_AI = "VENDOR_AI";

    public static EntityRef pacs(String refId, String studyUid, String accessionNo,
                                 String examNo, String examDate, String department) {
        return pacs(refId, studyUid, accessionNo, examNo, examDate, department, null);
    }

    public static EntityRef pacs(String refId, String studyUid, String accessionNo,
                                 String examNo, String examDate, String department, String laterality) {
        return new EntityRef(PACS, refId, studyUid, accessionNo, examNo, examDate, department,
                laterality, null, null);
    }

    public static EntityRef ris(String refId, String studyUid, String accessionNo,
                                String examNo, String examDate, String department) {
        return ris(refId, studyUid, accessionNo, examNo, examDate, department, null);
    }

    public static EntityRef ris(String refId, String studyUid, String accessionNo,
                                String examNo, String examDate, String department, String laterality) {
        return new EntityRef(RIS, refId, studyUid, accessionNo, examNo, examDate, department,
                laterality, null, null);
    }

    public static EntityRef vendor(String refId, String studyUid, String accessionNo,
                                   String examNo, String examDate, String department,
                                   String modelVersion, String deliveryBatch) {
        return vendor(refId, studyUid, accessionNo, examNo, examDate, department, null,
                modelVersion, deliveryBatch);
    }

    public static EntityRef vendor(String refId, String studyUid, String accessionNo,
                                   String examNo, String examDate, String department, String laterality,
                                   String modelVersion, String deliveryBatch) {
        return new EntityRef(VENDOR_AI, refId, studyUid, accessionNo, examNo, examDate, department,
                laterality, modelVersion, deliveryBatch);
    }
}

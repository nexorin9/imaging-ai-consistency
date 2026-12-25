package com.imagingai.consistency.im;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * IM 卡片出站隐私护栏：允许内部检查号 EXAM-xxxx 用于点回原句，
 * 但禁止患者姓名、住院号、身份证号、手机号、UID 与长数字进入卡片正文。
 */
public final class CardPrivacy {

    private static final Set<String> FORBIDDEN_FIELDS = Set.of(
            "patient_name", "patient_id", "patientname", "patientid", "name",
            "admission_no", "admissionno", "住院号", "姓名", "身份证号", "id_card", "idcard",
            "accession_no", "accessionno", "study_instance_uid", "studyuid",
            "sop_instance_uid", "report_id", "reportid", "报告号", "phone", "电话",
            "sex", "gender", "age", "birth_date");

    private static final Pattern IDENTIFIER_LABEL = Pattern.compile(
            "(?:姓名|患者姓名|住院号|报告号|检查号|身份证号)\\s*[:：]?\\s*\\S+");
    private static final Pattern UID = Pattern.compile("\\b\\d+(\\.\\d+){3,}\\b");
    private static final Pattern ID_CARD = Pattern.compile("\\b\\d{17}[\\dXx]\\b");
    private static final Pattern PHONE = Pattern.compile("\\b1[3-9]\\d{9}\\b");
    private static final Pattern LONG_NUMBER = Pattern.compile("\\b\\d{8,}\\b");

    private CardPrivacy() {
    }

    /** 去掉证据原句中的患者标识片段，保留部位 / 尺寸 / 数量与临床描述。 */
    public static String sanitize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return IDENTIFIER_LABEL.matcher(text).replaceAll(" ")
                .replaceAll(UID.pattern(), " ")
                .replaceAll(ID_CARD.pattern(), " ")
                .replaceAll(PHONE.pattern(), " ")
                .replaceAll(LONG_NUMBER.pattern(), " ")
                .replaceAll("\\s+", " ").trim();
    }

    /** 检查整个出站卡片 JSON 是否含禁用字段名或患者标识取值。 */
    public static boolean containsPatientIdentifier(String json) {
        if (json == null) {
            return false;
        }
        String lower = json.toLowerCase(Locale.ROOT);
        for (String field : FORBIDDEN_FIELDS) {
            if (lower.contains("\"" + field.toLowerCase(Locale.ROOT) + "\"")) {
                return true;
            }
        }
        return UID.matcher(json).find() || ID_CARD.matcher(json).find()
                || PHONE.matcher(json).find() || LONG_NUMBER.matcher(json).find();
    }

    public static void assertClean(String json) {
        if (containsPatientIdentifier(json)) {
            throw new IllegalArgumentException("卡片正文含患者标识，拒绝出站");
        }
    }
}

package com.imagingai.consistency.modelgateway;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 送模型文本的去标识器：只保留部位 / 尺寸 / 数量等属性值，剔除一切患者与检查标识。
 *
 * <p>既做输入侧裁剪（attributesOnly），也做出站请求体断言（containsPatientIdentifier），
 * 双向防止标识漏进模型请求。</p>
 */
public final class Deidentifier {

    private static final Set<String> FORBIDDEN_FIELDS = Set.of(
            "patient_name", "patient_id", "patientname", "patientid", "name",
            "admission_no", "admissionno", "住院号", "姓名", "身份证号", "id_card", "idcard",
            "exam_no", "examno", "检查号", "accession_no", "accessionno",
            "study_instance_uid", "studyuid", "studyinstanceuid", "sop_instance_uid",
            "report_id", "reportid", "报告号", "phone", "电话", "sex", "gender", "age", "birth_date");

    private static final Pattern UID = Pattern.compile("\\b\\d+(\\.\\d+){3,}\\b");
    private static final Pattern EXAM_OR_ACC = Pattern.compile("\\b(EXAM|ACC|RPT|STUDY)-[A-Za-z0-9_-]+\\b");
    private static final Pattern ID_CARD = Pattern.compile("\\b\\d{17}[\\dXx]\\b");
    private static final Pattern PHONE = Pattern.compile("\\b1[3-9]\\d{9}\\b");
    private static final Pattern LONG_NUMBER = Pattern.compile("\\b\\d{8,}\\b");
    private static final Pattern SIZE_OR_QTY = Pattern.compile(
            "\\d+(?:\\.\\d+)?\\s*(?:mm|cm|毫米|厘米|个|枚|处)|多发|散在|数个|多枚");
    private static final Pattern SITE = Pattern.compile(
            "[左右双]?(?:上|中|下)?(?:肺|肺叶|肺野|肺上叶|肺中叶|肺下叶|肺下叶背段|纵隔|胸膜|支气管)[^，。；,\\s]*");

    private Deidentifier() {
    }

    /** 只抽取部位 / 尺寸 / 数量属性值，拼接成送模型的去标识文本。 */
    public static String attributesOnly(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        // 先剔除标识片段，再抽取属性值，防止 UID / 住院号 / 检查号的数字被误当尺寸
        String stripped = raw
                .replaceAll("(?:姓名|患者|住院号|报告号|检查号|身份证号)\\s*[:：]?\\s*\\S+", " ")
                .replaceAll(EXAM_OR_ACC.pattern(), " ")
                .replaceAll(UID.pattern(), " ")
                .replaceAll(ID_CARD.pattern(), " ")
                .replaceAll(PHONE.pattern(), " ")
                .replaceAll(LONG_NUMBER.pattern(), " ");
        StringBuilder sb = new StringBuilder();
        var siteMatcher = SITE.matcher(stripped);
        while (siteMatcher.find()) {
            sb.append(siteMatcher.group()).append(' ');
        }
        var valueMatcher = SIZE_OR_QTY.matcher(stripped);
        while (valueMatcher.find()) {
            String token = valueMatcher.group().trim();
            if (!token.isEmpty()) {
                sb.append(token).append(' ');
            }
        }
        return sb.toString().trim().replaceAll("\\s+", " ");
    }

    /** 扫描整个出站请求体：命中任一患者标识字段名或取值即返回 true。 */
    public static boolean containsPatientIdentifier(String requestBody) {
        if (requestBody == null) {
            return false;
        }
        String lower = requestBody.toLowerCase(Locale.ROOT);
        for (String field : FORBIDDEN_FIELDS) {
            if (lower.contains("\"" + field.toLowerCase(Locale.ROOT) + "\"")) {
                return true;
            }
        }
        return UID.matcher(requestBody).find()
                || EXAM_OR_ACC.matcher(requestBody).find()
                || ID_CARD.matcher(requestBody).find()
                || PHONE.matcher(requestBody).find()
                || LONG_NUMBER.matcher(requestBody).find();
    }
}

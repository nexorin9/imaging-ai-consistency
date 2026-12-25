package com.imagingai.consistency.parse;

import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.ReportFinding;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 报告正文 → 病灶条目。
 *
 * <p>报告正文是半结构化中文段落：一段可能写一个病灶，也可能一句里写两个病灶
 * （「右肺下叶见结节影，最大径约 12mm；左肺上叶另见小结节影，最大径约 6mm。」），
 * 也可能只写部位不写尺寸。切分后每条都必须带原文锚点（行号 + 字符区间），
 * 好让每条对拍结论都能点回报告原句。</p>
 */
public final class ReportTextParser {

    private static final String EXAM_PREFIX = "检查号:";
    private static final String FINDINGS_PREFIX = "所见:";

    /** 尺寸：数值 + 单位（mm / cm / 毫米 / 厘米）。 */
    private static final Pattern SIZE_PATTERN =
            Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(mm|cm|毫米|厘米)");

    /** 数量不可确定的表述：多发 / 散在 / 多个 / 数个。 */
    private static final List<String> MULTI_MARKERS = List.of("多发", "散在", "多个", "数个", "多枚");

    /** 明确的病灶个数。 */
    private static final Pattern COUNT_PATTERN = Pattern.compile("(\\d+)\\s*(?:个|枚|处)");

    /** 一个检查号下的报告条目。 */
    public record ReportExam(String examNo, List<ReportFinding> findings) {
    }

    private ReportTextParser() {
    }

    /**
     * 解析报告正文文件。
     *
     * @param file UTF-8 文本，段落形如 {@code 检查号: EXAM-0001} + {@code 所见: ...}
     */
    public static List<ReportExam> parse(Path file) throws IOException {
        return parse(file.getFileName().toString(), Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    /** 解析报告正文文件（显式传入部位同义词表，避免逐条重读词表）。 */
    public static List<ReportExam> parse(Path file, SiteSynonyms synonyms) throws IOException {
        return parse(file.getFileName().toString(), Files.readAllLines(file, StandardCharsets.UTF_8), synonyms);
    }

    /** 解析报告正文行。 */
    public static List<ReportExam> parse(String source, List<String> lines) {
        return parse(source, lines, SiteSynonyms.loadDefault());
    }

    /** 解析报告正文行（显式传入部位同义词表）。 */
    public static List<ReportExam> parse(String source, List<String> lines, SiteSynonyms synonyms) {
        Map<String, List<ReportFinding>> byExam = new LinkedHashMap<>();
        String currentExam = null;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();

            if (trimmed.startsWith(EXAM_PREFIX)) {
                currentExam = trimmed.substring(EXAM_PREFIX.length()).trim();
                byExam.computeIfAbsent(currentExam, k -> new ArrayList<>());
                continue;
            }

            if (!trimmed.startsWith(FINDINGS_PREFIX)) {
                continue;
            }
            if (currentExam == null) {
                // 所见之前没有检查号 —— 该段落不属于任何一次检查，不猜。
                continue;
            }

            int contentStart = line.indexOf(FINDINGS_PREFIX) + FINDINGS_PREFIX.length();
            String content = line.substring(contentStart);
            int cursor = 0;
            while (cursor <= content.length()) {
                int sep = content.indexOf('；', cursor);
                int rawEnd = sep < 0 ? content.length() : sep;
                String raw = content.substring(cursor, rawEnd);
                String segment = raw.trim();
                if (!segment.isEmpty()) {
                    int lead = raw.length() - raw.stripLeading().length();
                    int absStart = contentStart + cursor + lead;
                    byExam.get(currentExam).add(buildFinding(currentExam, segment, source, i + 1, absStart, synonyms));
                }
                if (sep < 0) {
                    break;
                }
                cursor = sep + 1;
            }
        }

        List<ReportExam> exams = new ArrayList<>();
        for (Map.Entry<String, List<ReportFinding>> entry : byExam.entrySet()) {
            exams.add(new ReportExam(entry.getKey(), entry.getValue()));
        }
        return exams;
    }

    private static ReportFinding buildFinding(String examNo, String segment, String source, int line, int charStart,
                                              SiteSynonyms synonyms) {
        SiteSynonyms.Match site = synonyms.normalize(segment);

        // 部位表述先摘掉，剩下的文本才用于找数量线索 —— 否则「双肺散在」里的「散在」
        // 会被误当成数量不可确定的标志。
        String remainder = site.recognized()
                ? segment.replaceFirst(Pattern.quote(site.rawText()), " ")
                : segment;

        Double sizeValue = null;
        String sizeUnit = null;
        Matcher sizeMatcher = SIZE_PATTERN.matcher(remainder);
        if (sizeMatcher.find()) {
            sizeValue = Double.valueOf(sizeMatcher.group(1));
            sizeUnit = sizeMatcher.group(2);
        }

        Integer quantity = null;
        boolean quantityIndeterminate = false;
        String lower = remainder.toLowerCase(Locale.ROOT);
        boolean multi = MULTI_MARKERS.stream().anyMatch(lower::contains);
        if (multi) {
            quantityIndeterminate = true;
        } else {
            Matcher countMatcher = COUNT_PATTERN.matcher(remainder);
            if (countMatcher.find()) {
                quantity = Integer.valueOf(countMatcher.group(1));
            } else {
                quantity = 1; // 一句只描述一个病灶时，数量为 1
            }
        }

        return new ReportFinding(
                examNo,
                site.recognized() ? site.rawText() : segment,
                site.code(),
                site.recognized(),
                sizeValue,
                sizeUnit,
                quantity,
                quantityIndeterminate,
                segment,
                new Anchor(source, line, charStart, charStart + segment.length()));
    }
}

package com.imagingai.consistency.gold;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.Anchor;
import com.imagingai.consistency.model.ReportFinding;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 金标准夹具读取器 —— 只读 tests/gold/cases.json，并提供三集隔离所需的输入哈希。
 */
public final class GoldFixtureLoader {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private GoldFixtureLoader() {
    }

    /** 从路径加载夹具。 */
    public static GoldCase.Fixture load(Path file) throws IOException {
        return MAPPER.readValue(Files.readAllBytes(file), GoldCase.Fixture.class);
    }

    /** 从 classpath 加载夹具（回归任务用）。 */
    public static GoldCase.Fixture loadFromClasspath(String resource) throws IOException {
        try (InputStream in = GoldFixtureLoader.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("夹具资源不存在: classpath:" + resource);
            }
            return MAPPER.readValue(in, GoldCase.Fixture.class);
        }
    }

    /**
     * 输入哈希：检查号 + 两侧 finding 规范化（与 tests/gold/build_gold.py 算法一致），用于三集查重。
     */
    public static String inputHash(GoldCase c) {
        List<String> report = new ArrayList<>();
        for (GoldCase.Finding f : nvl(c.input().reportFindings())) {
            report.add(normFinding(f));
        }
        List<String> ai = new ArrayList<>();
        for (GoldCase.Finding f : nvl(c.input().aiAnnotations())) {
            ai.add(normFinding(f));
        }
        report.sort(Comparator.naturalOrder());
        ai.sort(Comparator.naturalOrder());
        String raw = c.input().examNo() + "|R=" + String.join(";", report) + "|A=" + String.join(";", ai);
        return sha256(raw);
    }

    private static String normFinding(GoldCase.Finding f) {
        return String.join(",",
                nvl(f.siteText()), nvl(f.siteCode()),
                f.sizeValue() == null ? "" : fmt(f.sizeValue()), nvl(f.sizeUnit()),
                f.quantity() == null ? "" : String.valueOf(f.quantity()),
                String.valueOf(f.quantityIndeterminate()));
    }

    private static String fmt(double v) {
        if (v == Math.rint(v)) {
            return String.valueOf((long) v);
        }
        return String.valueOf(v);
    }

    private static String sha256(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static <T> List<T> nvl(List<T> list) {
        return list == null ? List.of() : list;
    }

    /** 把夹具的一条报告 finding 转成产品内部结构（供回归任务复用）。 */
    public static ReportFinding toReportFinding(GoldCase.Input in, GoldCase.Finding f) {
        boolean recognized = f.siteCode() != null;
        return new ReportFinding(
                in.examNo(), f.siteText(), f.siteCode(), recognized,
                f.sizeValue(), f.sizeUnit(), f.quantity(), f.quantityIndeterminate(),
                f.siteText(), new Anchor("gold", 0, 0, f.siteText().length()));
    }

    /** 把夹具的一条 AI 标注 finding 转成产品内部结构（供回归任务复用）。 */
    public static AiAnnotation toAiAnnotation(GoldCase.Input in, GoldCase.Finding f) {
        boolean recognized = f.siteCode() != null;
        return new AiAnnotation(
                in.examNo(), nvl(f.modelVersion()), nvl(f.deliveryBatch()),
                f.siteText(), f.siteCode(), recognized,
                f.sizeValue(), f.sizeUnit(), f.quantity(), f.quantityIndeterminate(),
                f.siteText(), new Anchor("gold", 0, 0, f.siteText().length()), "");
    }
}

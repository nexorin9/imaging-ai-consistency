package com.imagingai.consistency.kappa;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.imagingai.consistency.gold.GoldCase;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 裁定记录回写：只写裁定字段与 labelers.adjudicated，
 * 原始两份标注（primary_* / secondary_*）和 expected_verdict 一律不动。
 */
public final class AdjudicationWriter {

    public record Adjudication(
            @JsonProperty("case_id") String caseId,
            @JsonProperty("verdict") String verdict,
            @JsonProperty("adjudicator") String adjudicator,
            @JsonProperty("adjudicated_at") String adjudicatedAt,
            @JsonProperty("note") String note) {
    }

    public record DecisionFile(@JsonProperty("decisions") List<Adjudication> decisions) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private AdjudicationWriter() {
    }

    public static DecisionFile readDecisions(Path file) throws IOException {
        return MAPPER.readValue(Files.readAllBytes(file), DecisionFile.class);
    }

    public static GoldCase.Fixture apply(GoldCase.Fixture fixture, List<Adjudication> decisions) {
        Map<String, Adjudication> byCase = new LinkedHashMap<>();
        for (Adjudication d : decisions) {
            if (d.caseId() == null || d.verdict() == null
                    || !CohenKappa.LABELS.contains(d.verdict())) {
                throw new IllegalArgumentException("裁定输入非法：" + d);
            }
            if (d.adjudicator() == null || d.adjudicator().isBlank()
                    || d.adjudicatedAt() == null || d.adjudicatedAt().isBlank()) {
                throw new IllegalArgumentException("裁定必须带裁定人与时间：" + d.caseId());
            }
            byCase.put(d.caseId(), d);
        }
        List<GoldCase> updated = new ArrayList<>();
        for (GoldCase c : fixture.cases()) {
            Adjudication d = byCase.get(c.caseId());
            if (d == null) {
                updated.add(c);
                continue;
            }
            updated.add(new GoldCase(
                    c.caseId(), c.input(), c.expectedVerdict(), c.expectedBasis(), c.isNegative(), c.basis(),
                    c.primaryVerdict(), c.primaryBasis(), c.secondaryVerdict(), c.secondaryBasis(),
                    d.verdict(), d.adjudicator(), d.adjudicatedAt(), d.note() == null ? "" : d.note(),
                    new GoldCase.Labelers(c.labelers().primary(), c.labelers().secondary(), true)));
        }
        for (String id : byCase.keySet()) {
            if (fixture.cases().stream().noneMatch(c -> c.caseId().equals(id))) {
                throw new IllegalArgumentException("夹具中不存在该 case_id：" + id);
            }
        }
        return new GoldCase.Fixture(fixture.meta(), updated);
    }

    public static Path write(Path target, GoldCase.Fixture fixture) throws IOException {
        Path parent = target.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(target, MAPPER.writerWithDefaultPrettyPrinter()
                .writeValueAsString(fixture) + "\n", StandardCharsets.UTF_8);
        return target;
    }
}

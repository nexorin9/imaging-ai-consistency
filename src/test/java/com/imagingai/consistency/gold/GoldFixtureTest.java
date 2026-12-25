package com.imagingai.consistency.gold;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 金标准夹具校验：例数 >=50、负样本占比 >=50%、四类负样本齐全、字段完整、
 * 内部哈希无重复、与 tests/stress 与 tests/samples 按输入哈希无交集。
 */
class GoldFixtureTest {

    private static Path goldFile() {
        return Path.of("tests", "gold", "cases.json").toAbsolutePath();
    }

    @Test
    void 夹具例数与负样本占比达标并输出两个数字() throws IOException {
        GoldCase.Fixture fx = GoldFixtureLoader.load(goldFile());
        List<GoldCase> cases = fx.cases();
        int total = cases.size();
        int negative = 0;
        for (GoldCase c : cases) {
            if (c.isNegative()) {
                negative++;
            }
        }
        assertTrue(total >= 50, "金标准至少 50 例，实际 " + total);
        double ratio = (double) negative / total;
        assertTrue(ratio >= 0.5, "负样本占比至少 50%，实际 " + ratio);

        Set<String> allowed = Set.of("CONSISTENT", "PARTIAL", "INCONSISTENT",
                "NEEDS_REVIEW", "LISTED_SEPARATELY", "REJECTED");
        for (GoldCase c : cases) {
            assertNotNull(c.caseId());
            assertNotNull(c.input());
            assertTrue(allowed.contains(c.expectedVerdict()), c.caseId() + " 非法判定: " + c.expectedVerdict());
            assertFalse(c.expectedBasis().isEmpty(), c.caseId() + " 缺依据规则编号");
            assertNotNull(c.basis(), c.caseId() + " 缺依据说明");
            assertNotNull(c.labelers(), c.caseId() + " 缺标注人信息");
        }
        System.out.println("GOLD_CASES total=" + total + " negative=" + negative
                + " negative_ratio=" + String.format("%.2f", ratio));
    }

    @Test
    void 四类负样本齐全() throws IOException {
        GoldCase.Fixture fx = GoldFixtureLoader.load(goldFile());
        long binding = fx.cases().stream().filter(c -> c.input().bindingCandidates() > 1).count();
        long absent = fx.cases().stream()
                .filter(c -> c.expectedVerdict().equals("NEEDS_REVIEW")
                        && c.input().aiAnnotations().isEmpty()
                        && !c.input().reportFindings().isEmpty()).count();
        long unmentioned = fx.cases().stream()
                .filter(c -> c.expectedVerdict().equals("LISTED_SEPARATELY")).count();
        long wrong = fx.cases().stream()
                .filter(c -> c.expectedVerdict().equals("PARTIAL")).count();
        long review = fx.cases().stream()
                .filter(c -> c.expectedVerdict().equals("NEEDS_REVIEW")
                        && !c.basis().contains("标注缺席")
                        && c.input().bindingCandidates() <= 1).count();

        assertEquals(8, binding, "绑定不唯一负样本应 8 例");
        assertEquals(4, absent, "AI 标注缺席负样本应 4 例");
        assertEquals(4, unmentioned, "报告未提及（单列）负样本应 4 例");
        assertEquals(8, wrong, "应判错（部分一致）负样本应 8 例");
        assertTrue(review >= 6, "需人工判定负样本应至少 6 例，实际 " + review);
    }

    @Test
    void 内部输入哈希无重复() throws IOException {
        GoldCase.Fixture fx = GoldFixtureLoader.load(goldFile());
        Set<String> hashes = new HashSet<>();
        for (GoldCase c : fx.cases()) {
            assertTrue(hashes.add(GoldFixtureLoader.inputHash(c)), "输入哈希重复: " + c.caseId());
        }
        assertEquals(fx.cases().size(), hashes.size());
    }

    @Test
    void 与压力集和样例集按输入哈希无交集() throws IOException {
        Set<String> goldHashes = new HashSet<>();
        for (GoldCase c : GoldFixtureLoader.load(goldFile()).cases()) {
            goldHashes.add(GoldFixtureLoader.inputHash(c));
        }
        // tests/stress 与 tests/samples 是生成器/边界样例，不参与通过判定；
        // 目录不存在时视为无交集，存在时对其中 cases.json 做哈希查重。
        for (String dirName : List.of("stress", "samples")) {
            Path cases = Path.of("tests", dirName, "cases.json");
            if (!Files.exists(cases)) {
                continue;
            }
            GoldCase.Fixture other = GoldFixtureLoader.load(cases);
            for (GoldCase c : other.cases()) {
                assertFalse(goldHashes.contains(GoldFixtureLoader.inputHash(c)),
                        "gold 与 tests/" + dirName + " 输入哈希交集: " + c.caseId());
            }
        }
        // 夹具与压力集物理分开：gold 目录内不得出现 stress 夹具文件
        List<String> stressMarkers = new ArrayList<>();
        try (var stream = Files.list(Path.of("tests", "gold"))) {
            stream.forEach(p -> {
                if (p.getFileName().toString().contains("stress")) {
                    stressMarkers.add(p.getFileName().toString());
                }
            });
        }
        assertTrue(stressMarkers.isEmpty(), "gold 目录内不应有压力集文件: " + stressMarkers);
    }
}

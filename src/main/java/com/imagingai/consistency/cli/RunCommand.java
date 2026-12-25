package com.imagingai.consistency.cli;

import com.imagingai.consistency.adapter.ConformanceRunner;
import com.imagingai.consistency.benchmark.BenchmarkReport;
import com.imagingai.consistency.benchmark.BenchmarkReportWriter;
import com.imagingai.consistency.benchmark.BenchmarkRunner;
import com.imagingai.consistency.binding.BatchAssessment;
import com.imagingai.consistency.compare.CriticalValueCase;
import com.imagingai.consistency.compare.CriticalValueRule;
import com.imagingai.consistency.compare.CriticalValueRules;
import com.imagingai.consistency.compare.RejectionClassifier;
import com.imagingai.consistency.compare.VerdictEngine;
import com.imagingai.consistency.im.CallbackConfig;
import com.imagingai.consistency.im.CallbackServer;
import com.imagingai.consistency.state.StateStore;
import com.imagingai.consistency.gold.GoldCase;
import com.imagingai.consistency.gold.GoldFixtureLoader;
import com.imagingai.consistency.kappa.AdjudicationWriter;
import com.imagingai.consistency.kappa.KappaReport;
import com.imagingai.consistency.kappa.KappaReportWriter;
import com.imagingai.consistency.kappa.KappaRunner;
import com.imagingai.consistency.gold.GoldRegressionReport;
import com.imagingai.consistency.gold.GoldRegressionRunner;
import com.imagingai.consistency.gold.GoldReportWriter;
import com.imagingai.consistency.metrics.MetricsEngine;
import com.imagingai.consistency.metrics.PlannedDenominator;
import com.imagingai.consistency.metrics.MetricsRegistry;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.CsvAnnotationParser;
import com.imagingai.consistency.parse.JsonAnnotationParser;
import com.imagingai.consistency.parse.ReportTextParser;
import com.imagingai.consistency.parse.SiteSynonyms;
import com.imagingai.consistency.report.BatchAssessmentWriter;
import com.imagingai.consistency.report.CriticalValueWriter;
import com.imagingai.consistency.report.MetricsWriter;
import com.imagingai.consistency.report.ReviewListWriter;
import com.imagingai.consistency.report.VerdictCsvWriter;
import com.imagingai.consistency.scale.ScaleBenchmarkRunner;
import com.imagingai.consistency.scale.ScaleReport;
import com.imagingai.consistency.scale.ScaleReportWriter;

import java.io.IOException;
import java.io.PrintStream;
import java.sql.SQLException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 运维通道 CLI —— 跑一批 / 看一批。
 *
 * <p>产品的主交互面是群消息流（IM 卡片），CLI 是运维与排障通道：一条命令跑完一批，
 * 落盘可核对的产物。</p>
 */
public final class RunCommand {

    private static final MetricsRegistry METRICS_REGISTRY = new MetricsRegistry();

    private RunCommand() {
    }

    /** 执行入口。返回进程退出码。 */
    public static int execute(String[] args, PrintStream out) {
        if (args.length == 0) {
            usage(out);
            return 2;
        }
        String sub = args[0];
        switch (sub) {
            case "run":
                return run(args, out);
            case "demo":
                return DemoPipeline.execute(args, out);
            case "serve":
                return serve(args, out);
            case "batch":
                return batch(args, out);
            case "verify":
                return verify(args, out);
            case "audit":
                return audit(args, out);
            case "gold":
                return gold(out);
            case "benchmark":
                return benchmark(out);
            case "kappa":
                return kappa(out);
            case "adjudicate":
                return adjudicate(args, out);
            case "scale":
                return scale(args, out);
            case "help":
            case "--help":
            case "-h":
                usage(out);
                return 0;
            default:
                out.println("未知子命令：" + sub);
                usage(out);
                return 2;
        }
    }

    private static void usage(PrintStream out) {
        out.println("影像 AI 模型一致性评估系统 —— 运维通道");
        out.println();
        out.println("用法：");
        out.println("  serve                       # 常驻本机 127.0.0.1 回调服务（仅运维通道）");
        out.println("  run --batch <id> --samples <dir>  # 跑一批并写结构化日志、摘要与审计");
        out.println("  demo --samples <dir>              # 一条命令跑通评估表→人工确认→写回拿回执号");
        out.println("  batch --cron [--samples <dir>]    # 按定时任务口径跑一批");
        out.println("  verify                      # 校验三路取数一致性与错误码文档");
        out.println("  audit --batch <id>          # 回溯该批审计记录");
        out.println("  java -jar imaging-ai-consistency.jar run --batch <批次号> --samples <样例目录> [选项]");
        out.println("  java -jar imaging-ai-consistency.jar gold     # 60 例金标准回归，写 reports/");
        out.println("  java -jar imaging-ai-consistency.jar benchmark # 简单规则基线 vs 本产品，写 reports/");
        out.println("  java -jar imaging-ai-consistency.jar kappa      # 双标一致性 Kappa + 分歧清单，写 reports/");
        out.println("  java -jar imaging-ai-consistency.jar adjudicate --decisions <file> [--fixture <file>]");
        out.println("  java -jar imaging-ai-consistency.jar scale [--input <ndjson>] [--n <n>] [--small-n <n>] [--chunk <n>]");
        out.println();
        out.println("选项：");
        out.println("  --batch <id>              批次号（默认 demo）");
        out.println("  --samples <dir>           样例目录：*.txt 为报告正文，*.csv / *.json 为厂商标注交付清单");
        out.println("  --report <file>           指定报告正文（可重复；不给则取样例目录下全部 *.txt）");
        out.println("  --annotation <file>       指定厂商标注交付清单（可重复；不给则取 *.csv / *.json）");
        out.println("  --out <dir>               产物目录（默认 out）");
        out.println("  --planned <n>             本批计划抽查例数（分母；不给则按输入去重检查号计）");
        out.println("  --size-tolerance-mm <n>   尺寸容差，单位毫米（默认 1.0）；阈值写进产物供复算");
    }

    private static int gold(PrintStream out) {
        try {
            GoldRegressionReport report = new GoldRegressionRunner()
                    .run(GoldFixtureLoader.load(Paths.get("tests", "gold", "cases.json")));
            List<Path> files = GoldReportWriter.write(Paths.get("reports"), report);
            out.println("GOLD_REPORT cases=" + report.total() + " negative=" + report.negative()
                    + " precision=" + String.format("%.4f", report.metrics().precision())
                    + " recall=" + String.format("%.4f", report.metrics().recall())
                    + " reject_rate=" + String.format("%.4f", report.metrics().rejectRate())
                    + " passed=" + report.passed()
                    + " misjudged=" + report.misjudged().size());
            for (Path file : files) {
                out.println("产物：" + file);
            }
            if (!report.passed()) {
                out.println("金标准未达阈值，详见 reports/misjudged.md");
                return 1;
            }
            return 0;
        } catch (IOException e) {
            out.println("金标准回归失败：" + e.getMessage());
            return 1;
        }
    }

    private static int scale(String[] args, PrintStream out) {
        Path input = Paths.get("tests", "stress", "cases.ndjson");
        int n = 600;
        int smallN = 300;
        int chunk = 50;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if ("--input".equals(arg) && i + 1 < args.length) {
                input = Paths.get(args[++i]);
            } else if ("--n".equals(arg) && i + 1 < args.length) {
                n = Integer.parseInt(args[++i]);
            } else if ("--small-n".equals(arg) && i + 1 < args.length) {
                smallN = Integer.parseInt(args[++i]);
            } else if ("--chunk".equals(arg) && i + 1 < args.length) {
                chunk = Integer.parseInt(args[++i]);
            }
        }
        try {
            int available = (int) Files.lines(input).count();
            if (available < n) {
                out.println("压力集例数不足：" + available + " < " + n);
                return 1;
            }
            ScaleBenchmarkRunner runner = new ScaleBenchmarkRunner();
            runner.run(input, chunk, "scale-warmup");
            Path smallInput = firstLines(input, smallN);
            ScaleBenchmarkRunner.RunResult small = runner.run(smallInput, chunk, "scale-small");
            List<ScaleBenchmarkRunner.RunResult> a = new ArrayList<>();
            List<ScaleBenchmarkRunner.RunResult> b = new ArrayList<>();
            for (int i = 0; i < 15; i++) {
                a.add(runner.run(input, chunk, "scale-run-1-" + i));
                b.add(runner.run(input, chunk, "scale-run-2-" + i));
            }
            ScaleBenchmarkRunner.RunResult first = ScaleBenchmarkRunner.medianOf(a);
            ScaleBenchmarkRunner.RunResult second = ScaleBenchmarkRunner.medianOf(b);
            ScaleReport report = ScaleReport.of(n, chunk, small, first, second);
            Path md = ScaleReportWriter.write(Paths.get("reports"), report);
            out.println("SCALE n=" + n + " chunk=" + chunk
                    + " seconds=" + String.format("%.3f", first.totalNanos() / 1e9)
                    + "/" + String.format("%.3f", second.totalNanos() / 1e9)
                    + " variance=" + String.format("%.4f", report.timeVariance())
                    + " peak_growth_mb=" + String.format("%.2f", first.peakGrowthBytes() / 1048576.0)
                    + " small_peak_growth_mb=" + String.format("%.2f", small.peakGrowthBytes() / 1048576.0)
                    + " memory_ratio=" + String.format("%.2f", report.memoryGrowthRatio())
                    + " recheck_rows=" + first.recheckRows()
                    + " recheck_diff=" + first.recheckDifferences()
                    + " passed=" + report.passed());
            out.println("产物：" + md);
            return report.passed() ? 0 : 1;
        } catch (IOException | IllegalArgumentException e) {
            out.println("规模基准失败：" + e.getMessage());
            return 1;
        }
    }

    private static Path firstLines(Path src, int n) throws IOException {
        Path target = Files.createTempFile("scale-small-", ".ndjson");
        try (java.util.stream.Stream<String> lines = Files.lines(src, StandardCharsets.UTF_8)) {
            Files.write(target, lines.limit(n).toList(), StandardCharsets.UTF_8);
        }
        return target;
    }

    private static int kappa(PrintStream out) {
        try {
            KappaReport report = new KappaRunner()
                    .run(GoldFixtureLoader.load(Paths.get("tests", "gold", "cases.json")));
            List<Path> files = KappaReportWriter.write(Paths.get("reports"), report);
            out.println("KAPPA total=" + report.result().total()
                    + " agreements=" + report.result().agreements()
                    + " disagreements=" + report.result().disagreements()
                    + " po=" + String.format("%.6f", report.result().observedAgreement())
                    + " pe=" + String.format("%.6f", report.result().expectedAgreement())
                    + " kappa=" + String.format("%.6f", report.result().kappa()));
            for (Path file : files) {
                out.println("产物：" + file);
            }
            return 0;
        } catch (IOException e) {
            out.println("Kappa 计算失败：" + e.getMessage());
            return 1;
        }
    }

    private static int adjudicate(String[] args, PrintStream out) {
        Path fixture = Paths.get("tests", "gold", "cases.json");
        Path decisions = null;
        for (int i = 1; i < args.length; i++) {
            if ("--decisions".equals(args[i]) && i + 1 < args.length) {
                decisions = Paths.get(args[++i]);
            } else if ("--fixture".equals(args[i]) && i + 1 < args.length) {
                fixture = Paths.get(args[++i]);
            }
        }
        if (decisions == null) {
            out.println("缺少 --decisions <file>");
            return 2;
        }
        try {
            AdjudicationWriter.DecisionFile file = AdjudicationWriter.readDecisions(decisions);
            GoldCase.Fixture current = GoldFixtureLoader.load(fixture);
            GoldCase.Fixture updated = AdjudicationWriter.apply(current, file.decisions());
            Path written = AdjudicationWriter.write(fixture, updated);
            out.println("ADJUDICATED cases=" + current.cases().size()
                    + " decisions=" + file.decisions().size()
                    + " target=" + written);
            return 0;
        } catch (IOException | IllegalArgumentException e) {
            out.println("裁定回写失败：" + e.getMessage());
            return 1;
        }
    }

    private static int benchmark(PrintStream out) {
        try {
            BenchmarkReport report = new BenchmarkRunner()
                    .run(GoldFixtureLoader.load(Paths.get("tests", "gold", "cases.json")));
            List<Path> files = BenchmarkReportWriter.write(Paths.get("reports"), report);
            out.println("BENCHMARK cases=" + report.total()
                    + " baseline_correct=" + report.baselineCorrect()
                    + " product_correct=" + report.productCorrect()
                    + " baseline_accuracy=" + String.format("%.4f", report.baselineAccuracy())
                    + " product_accuracy=" + String.format("%.4f", report.productAccuracy())
                    + " accuracy_delta=" + String.format("%.4f", report.accuracyDelta())
                    + " fingerprint=" + report.fingerprint());
            for (Path file : files) {
                out.println("产物：" + file);
            }
            return 0;
        } catch (IOException e) {
            out.println("基线对比失败：" + e.getMessage());
            return 1;
        }
    }

    private static boolean helpRequested(String[] args) {
        for (int i = 1; i < args.length; i++) {
            if ("--help".equals(args[i]) || "-h".equals(args[i])) {
                return true;
            }
        }
        return false;
    }

    private static int serve(String[] args, PrintStream out) {
        if (helpRequested(args)) {
            out.println("serve：启动仅绑 127.0.0.1 的 IM 按钮回调服务；凭据读 CF_IM_CALLBACK_PORT / CF_IM_SECRET / CF_IM_CALLBACK_TOKEN");
            return 0;
        }
        Path alertLog = Paths.get("reports", "callback-alerts.jsonl");
        for (int i = 1; i < args.length; i++) {
            if ("--alert-log".equals(args[i]) && i + 1 < args.length) {
                alertLog = Paths.get(args[++i]);
            }
        }
        try (StateStore store = new StateStore("jdbc:sqlite:state.db")) {
            CallbackConfig cfg = CallbackConfig.fromEnv();
            CallbackServer server = new CallbackServer(cfg, store, alertLog);
            server.start();
            out.println("SERVE listening=127.0.0.1:" + server.port() + " alert_log=" + alertLog);
            out.flush();
            while (System.in.read() != -1) {
                // 常驻直到标准输入结束（运维退出）
            }
            server.stop();
            return 0;
        } catch (IllegalStateException e) {
            out.println("SERVE_ERROR " + e.getMessage());
            return 2;
        } catch (IOException | SQLException e) {
            out.println("SERVE_ERROR " + e.getMessage());
            return 1;
        }
    }

    private static int batch(String[] args, PrintStream out) {
        if (helpRequested(args)) {
            out.println("batch --cron [--samples <dir>] [--out <dir>] [--log-dir <dir>] [--audit-db <file>]：定时批跑");
            return 0;
        }
        if (args.length < 2 || !"--cron".equals(args[1])) {
            out.println("batch 子命令需要 --cron");
            return 2;
        }
        String batchId = "B-CRON-" + java.time.LocalDateTime.now().format(
                java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        List<String> forwarded = new ArrayList<>(List.of("run", "--batch", batchId,
                "--samples", "tests/samples"));
        for (int i = 2; i < args.length; i++) {
            forwarded.add(args[i]);
        }
        return run(forwarded.toArray(String[]::new), out);
    }

    private static int verify(String[] args, PrintStream out) {
        if (helpRequested(args)) {
            out.println("verify：校验金标准三路取数一致性与错误码矩阵文档");
            return 0;
        }
        try {
            ConformanceRunner.Result result = ConformanceRunner.run(
                    Paths.get("tests", "gold", "cases.json"),
                    Paths.get("reports", "conformance-diff.md"));
            out.println("VERIFY conformance_cases=" + result.expectedExams().size()
                    + " differences=" + result.differences().size()
                    + " error_codes=" + com.imagingai.consistency.adapter.ErrorCatalog.values().length
                    + " report=reports/conformance-diff.md");
            if (!result.differences().isEmpty()) {
                for (String diff : result.differences()) {
                    out.println("  差异：" + diff);
                }
                return 1;
            }
            return 0;
        } catch (Exception e) {
            out.println("VERIFY_ERROR " + e.getMessage());
            return 1;
        }
    }

    private static int audit(String[] args, PrintStream out) {
        if (helpRequested(args)) {
            out.println("audit --batch <id> [--audit-db <file>]：回溯该批审计记录（结果等级 0 / 4 / 8 / 12）");
            return 0;
        }
        String batchId = null;
        Path db = Paths.get("audit.db");
        for (int i = 1; i < args.length; i++) {
            if ("--batch".equals(args[i]) && i + 1 < args.length) {
                batchId = args[++i];
            } else if ("--audit-db".equals(args[i]) && i + 1 < args.length) {
                db = Paths.get(args[++i]);
            }
        }
        if (batchId == null) {
            out.println("audit 需要 --batch <id>");
            return 2;
        }
        try (AuditStore store = new AuditStore("jdbc:sqlite:" + db)) {
            List<AuditStore.AuditEvent> events = store.listByBatch(batchId);
            for (AuditStore.AuditEvent event : events) {
                out.println(event.line());
            }
            out.println("AUDIT_SUMMARY batch_id=" + batchId + " events=" + events.size());
            return 0;
        } catch (SQLException e) {
            out.println("AUDIT_ERROR " + e.getMessage());
            return 1;
        }
    }

    private static int run(String[] args, PrintStream out) {
        if (helpRequested(args)) {
            usage(out);
            return 0;
        }
        String batch = "demo";
        Path samples = null;
        Path outDir = Paths.get("out");
        Path logDir = Paths.get("logs");
        Path auditDb = Paths.get("audit.db");
        String modelVersion = "v3.2";
        String confirmedBy = "";
        String receiptNo = "";
        double toleranceMm = 1.0;
        Integer planned = null;
        List<Path> reportFiles = new ArrayList<>();
        List<Path> annotationFiles = new ArrayList<>();

        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--batch":
                    batch = requireValue(args, ++i, "--batch", out);
                    break;
                case "--samples":
                    samples = Paths.get(requireValue(args, ++i, "--samples", out));
                    break;
                case "--report":
                    reportFiles.add(Paths.get(requireValue(args, ++i, "--report", out)));
                    break;
                case "--annotation":
                    annotationFiles.add(Paths.get(requireValue(args, ++i, "--annotation", out)));
                    break;
                case "--out":
                    outDir = Paths.get(requireValue(args, ++i, "--out", out));
                    break;
                case "--log-dir":
                    logDir = Paths.get(requireValue(args, ++i, "--log-dir", out));
                    break;
                case "--audit-db":
                    auditDb = Paths.get(requireValue(args, ++i, "--audit-db", out));
                    break;
                case "--model-version":
                    modelVersion = requireValue(args, ++i, "--model-version", out);
                    break;
                case "--confirmed-by":
                    confirmedBy = requireValue(args, ++i, "--confirmed-by", out);
                    break;
                case "--receipt":
                    receiptNo = requireValue(args, ++i, "--receipt", out);
                    break;
                case "--planned":
                    try {
                        planned = Integer.valueOf(requireValue(args, ++i, "--planned", out));
                    } catch (NumberFormatException e) {
                        out.println("--planned 需要一个非负整数");
                        return 2;
                    }
                    break;
                case "--size-tolerance-mm":
                    try {
                        toleranceMm = Double.parseDouble(requireValue(args, ++i, "--size-tolerance-mm", out));
                    } catch (NumberFormatException e) {
                        out.println("--size-tolerance-mm 需要一个数字");
                        return 2;
                    }
                    break;
                default:
                    out.println("未知参数：" + arg);
                    usage(out);
                    return 2;
            }
        }

        if (samples == null && reportFiles.isEmpty() && annotationFiles.isEmpty()) {
            out.println("缺少输入：请用 --samples 指定样例目录，或用 --report / --annotation 指定文件");
            usage(out);
            return 2;
        }

        try {
            if (samples != null) {
                if (!Files.isDirectory(samples)) {
                    out.println("样例目录不存在：" + samples);
                    return 1;
                }
                try (Stream<Path> files = Files.list(samples)) {
                    List<Path> all = files.filter(Files::isRegularFile).sorted().toList();
                    for (Path p : all) {
                        String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (name.endsWith(".txt")) {
                            reportFiles.add(p);
                        } else if (name.endsWith(".csv") || name.endsWith(".json")) {
                            annotationFiles.add(p);
                        }
                    }
                }
            }

            if (reportFiles.isEmpty()) {
                out.println("未找到报告正文（样例目录下应有 *.txt，或用 --report 指定）");
                return 1;
            }
            if (annotationFiles.isEmpty()) {
                out.println("未找到厂商标注交付清单（样例目录下应有 *.csv / *.json，或用 --annotation 指定）");
                return 1;
            }

            SiteSynonyms synonyms = SiteSynonyms.loadDefault();

            List<ReportTextParser.ReportExam> reportExams = new ArrayList<>();
            for (Path file : reportFiles) {
                reportExams.addAll(ReportTextParser.parse(file, synonyms));
            }

            List<AiAnnotation> annotations = new ArrayList<>();
            List<DirtyLine> dirtyRows = new ArrayList<>();
            Map<String, String> deliveryInfo = new LinkedHashMap<>();
            for (Path file : annotationFiles) {
                String name = file.getFileName().toString();
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".json")) {
                    JsonAnnotationParser.Delivery delivery = JsonAnnotationParser.parse(file, synonyms);
                    annotations.addAll(delivery.annotations());
                    for (JsonAnnotationParser.DirtyRow d : delivery.dirtyRows()) {
                        dirtyRows.add(new DirtyLine(name, d.line(), d.reason()));
                    }
                    deliveryInfo.put(name, delivery.encoding());
                } else {
                    CsvAnnotationParser.Delivery delivery = CsvAnnotationParser.parse(file, synonyms);
                    annotations.addAll(delivery.annotations());
                    for (CsvAnnotationParser.DirtyRow d : delivery.dirtyRows()) {
                        dirtyRows.add(new DirtyLine(name, d.line(), d.reason()));
                    }
                    deliveryInfo.put(name, delivery.encoding() + "（空行 " + delivery.blankLines()
                            + "，表头前说明 " + delivery.preambleLines() + " 行）");
                }
            }

            LinkedHashSet<String> examNos = new LinkedHashSet<>();
            for (ReportTextParser.ReportExam exam : reportExams) {
                examNos.add(exam.examNo());
            }
            for (AiAnnotation annotation : annotations) {
                examNos.add(annotation.examNo());
            }
            int plannedCount = planned == null ? examNos.size() : planned;
            if (plannedCount < 0) {
                out.println("--planned 不能为负数");
                return 2;
            }

            List<CriticalValueRule> criticalRules = CriticalValueRules.loadDefault();
            VerdictEngine engine = new VerdictEngine(toleranceMm, criticalRules);
            List<Verdict> verdicts = new ArrayList<>(engine.compare(batch, reportExams, annotations));

            // 脏行不进对拍，但也不许悄悄丢掉 —— 单列进「需人工判定」清单（规则 R11）。
            int seq = verdicts.size();
            for (DirtyLine d : dirtyRows) {
                seq++;
                verdicts.add(new Verdict(
                        "V-" + seq, batch, "", "", "",
                        OverallVerdict.REJECTED,
                        null, null, null,
                        null, toleranceMm,
                        List.of("R11"),
                        "ANNOTATION_ROW_UNUSABLE",
                        d.reason() + "（" + d.source() + ":" + d.line() + "）",
                        null, null, null,
                        null, null, null));
            }

            List<Path> files = new ArrayList<>(VerdictCsvWriter.write(outDir, verdicts));
            long comparableCount = verdicts.stream().filter(v -> v.overall().isComparable()).count();
            long consistentCount = verdicts.stream()
                    .filter(v -> v.overall() == OverallVerdict.CONSISTENT).count();
            BatchAssessment assessment = BatchAssessment.of(
                    batch, List.of(), (int) comparableCount, (int) consistentCount);
            files.addAll(BatchAssessmentWriter.write(outDir, assessment));
            files.addAll(ReviewListWriter.write(outDir, batch, RejectionClassifier.fromBatch(verdicts)));
            List<CriticalValueCase> criticalCases = new ArrayList<>();
            for (Verdict v : verdicts) {
                CriticalValueCase.fromVerdict(v, criticalRules).ifPresent(criticalCases::add);
            }
            files.addAll(CriticalValueWriter.write(outDir, batch, criticalCases));

            com.imagingai.consistency.metrics.BatchMetrics metrics = METRICS_REGISTRY.freeze(
                    new MetricsEngine().calculate(batch,
                            PlannedDenominator.fromOrder(plannedCount, batch),
                            verdicts, List.of(), Map.of()));
            files.addAll(MetricsWriter.write(outDir, metrics));

            int fetchedRows = reportExams.size() + annotations.size();
            int failed = metrics.notFetchedCount() + metrics.rejectedCount();
            int degraded = metrics.needsReviewCount() + dirtyRows.size();
            StructuredLogger.BatchSummary summary = new StructuredLogger.BatchSummary(
                    batch, fetchedRows, (int) comparableCount,
                    confirmedBy.isEmpty() ? 0 : (int) consistentCount,
                    failed, degraded, receiptNo.isEmpty() ? "DRAFT" : "WRITTEN_BACK");
            Path structuredLog = logDir.resolve("structured.jsonl");
            Path summaryLog = logDir.resolve("batch-summary.log");
            StructuredLogger.log(structuredLog, "OBJECT_FETCH", batch, "",
                    dirtyRows.isEmpty() ? "" : "ANNOTATION_ROW_UNUSABLE",
                    "取回报告 " + reportExams.size() + " 条、标注 " + annotations.size() + " 条");
            StructuredLogger.log(structuredLog, "BATCH_ASSESS", batch, "", "",
                    metrics.evaluationLine());
            StructuredLogger.summary(summaryLog, summary);
            out.println(summary.line());
            int outcome = dirtyRows.isEmpty() ? AuditStore.SUCCESS : AuditStore.MINOR_FAILURE;
            try (AuditStore audit = new AuditStore("jdbc:sqlite:" + auditDb)) {
                audit.record(AuditStore.AuditEvent.of(AuditStore.EVENT_OBJECT_FETCH, outcome,
                        "运维通道", batch, modelVersion, fetchedRows, verdicts.size(),
                        confirmedBy, receiptNo, failed, degraded, "取数落盘"));
                audit.record(AuditStore.AuditEvent.of(AuditStore.EVENT_BATCH_ASSESS, outcome,
                        "对拍内核", batch, modelVersion, fetchedRows, verdicts.size(),
                        confirmedBy, receiptNo, failed, degraded, metrics.evaluationLine()));
                if (!receiptNo.isEmpty()) {
                    audit.record(AuditStore.AuditEvent.of(AuditStore.EVENT_WRITE_BACK,
                            AuditStore.SUCCESS, confirmedBy, batch, modelVersion,
                            fetchedRows, verdicts.size(), confirmedBy, receiptNo,
                            failed, degraded, "已写回台账"));
                }
            }

            printSummary(out, batch, samples, reportFiles, deliveryInfo, verdicts, dirtyRows, files, outDir, toleranceMm);
            return 0;
        } catch (SQLException e) {
            recordFailure(logDir, auditDb, batch, modelVersion, "RUN_AUDIT_ERROR", e.getMessage());
            out.println("运行失败：" + e.getMessage());
            return 1;
        } catch (IOException e) {
            recordFailure(logDir, auditDb, batch, modelVersion, "RUN_IO_ERROR", e.getMessage());
            out.println("运行失败：" + e.getMessage());
            return 1;
        } catch (RuntimeException e) {
            recordFailure(logDir, auditDb, batch, modelVersion, "RUN_RUNTIME_ERROR", e.getMessage());
            out.println("运行失败：" + e.getClass().getSimpleName() + ": " + e.getMessage());
            return 1;
        }
    }

    private static void recordFailure(Path logDir, Path auditDb, String batch,
                                      String modelVersion, String errorCode, String message) {
        try {
            StructuredLogger.log(logDir.resolve("structured.jsonl"), "RUN", batch,
                    "", errorCode, message == null ? "" : message);
            try (AuditStore audit = new AuditStore("jdbc:sqlite:" + auditDb)) {
                audit.record(AuditStore.AuditEvent.of(AuditStore.EVENT_BATCH_ASSESS,
                        AuditStore.SERIOUS_FAILURE, "运维通道", batch, modelVersion,
                        0, 0, "", "", 1, 0, errorCode));
            }
        } catch (Exception ignored) {
            // 失败记录本身不得覆盖原始错误信息
        }
    }

    private static void printSummary(PrintStream out, String batch, Path samples,
                                     List<Path> reportFiles, Map<String, String> deliveryInfo,
                                     List<Verdict> verdicts, List<DirtyLine> dirtyRows,
                                     List<Path> files, Path outDir, double toleranceMm) {
        Map<OverallVerdict, Integer> counts = new LinkedHashMap<>();
        for (Verdict v : verdicts) {
            counts.merge(v.overall(), 1, Integer::sum);
        }

        out.println("批次 " + batch + (samples == null ? "" : " · 样例目录 " + samples));
        for (Path f : reportFiles) {
            out.println("报告正文：" + f.getFileName());
        }
        for (Map.Entry<String, String> e : deliveryInfo.entrySet()) {
            out.println("交付清单：" + e.getKey() + "（编码 " + e.getValue() + "）");
        }
        out.println("尺寸容差：" + toleranceMm + " mm（写进产物，评审方可复算）");
        out.println();
        out.println("对拍结论 " + counts.getOrDefault(OverallVerdict.CONSISTENT, 0) + " 一致 / "
                + counts.getOrDefault(OverallVerdict.PARTIAL, 0) + " 部分一致 / "
                + counts.getOrDefault(OverallVerdict.INCONSISTENT, 0) + " 不一致");
        out.println("需人工判定 " + counts.getOrDefault(OverallVerdict.NEEDS_REVIEW, 0)
                + " · 单列 " + counts.getOrDefault(OverallVerdict.LISTED_SEPARATELY, 0)
                + " · 拒判 " + counts.getOrDefault(OverallVerdict.REJECTED, 0)
                + " · 脏行 " + dirtyRows.size() + "（不参与对拍）");

        Verdict first = verdicts.stream().filter(v -> v.overall().isComparable()).findFirst().orElse(null);
        if (first != null) {
            out.println();
            out.println("首条结论 " + first.verdictId() + "：" + first.examNo()
                    + " 部位=" + label(first.site()) + " 尺寸=" + label(first.size())
                    + " 数量=" + label(first.quantity())
                    + " → " + first.overall().label()
                    + "（规则 " + String.join("、", first.ruleIds()) + "）");
            out.println("  报告原句：" + first.reportEvidence() + "（" + first.reportSource() + ":" + first.reportLine() + "）");
            out.println("  标注原句：" + first.aiEvidence() + "（" + first.aiSource() + ":" + first.aiLine() + "）");
        }
        for (DirtyLine d : dirtyRows) {
            out.println("  脏行：" + d.source() + ":" + d.line() + " " + d.reason() + "（不参与对拍）");
        }
        out.println();
        for (Path f : files) {
            out.println("产物：" + f);
        }
    }

    /** 不可用的交付行。 */
    private record DirtyLine(String source, int line, String reason) {
    }

    private static String label(com.imagingai.consistency.model.DimensionVerdict v) {
        return v == null ? "-" : v.label();
    }

    private static String requireValue(String[] args, int index, String option, PrintStream out) {
        if (index >= args.length) {
            out.println(option + " 需要一个值");
        }
        return args[index];
    }
}

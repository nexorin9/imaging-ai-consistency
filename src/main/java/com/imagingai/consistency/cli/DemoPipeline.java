package com.imagingai.consistency.cli;

import com.imagingai.consistency.compare.CriticalValueRule;
import com.imagingai.consistency.compare.CriticalValueRules;
import com.imagingai.consistency.compare.VerdictEngine;
import com.imagingai.consistency.metrics.BatchMetrics;
import com.imagingai.consistency.metrics.MetricsEngine;
import com.imagingai.consistency.metrics.PlannedDenominator;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.model.OverallVerdict;
import com.imagingai.consistency.model.Verdict;
import com.imagingai.consistency.parse.CsvAnnotationParser;
import com.imagingai.consistency.parse.JsonAnnotationParser;
import com.imagingai.consistency.parse.ReportTextParser;
import com.imagingai.consistency.parse.SiteSynonyms;
import com.imagingai.consistency.report.AssessmentTableExporter;
import com.imagingai.consistency.state.BatchState;
import com.imagingai.consistency.state.BatchStateMachine;
import com.imagingai.consistency.state.ReviewGate;
import com.imagingai.consistency.state.StateStore;
import com.imagingai.consistency.writeback.WritebackConfig;
import com.imagingai.consistency.writeback.WritebackOrchestrator;
import com.imagingai.consistency.writeback.WritebackRecord;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 一条命令跑通主业务路径：造样例（由 demo.sh 调用样例生成器）→ 跑批次 → 出评估表 →
 * 人工确认闸门 → 真实 HTTP 写回拿回执号 → 结构化日志与审计。
 *
 * <p>台账地址与 Bearer 凭据强制读环境变量，绝不落盘；未确认草稿不得写回。</p>
 */
public final class DemoPipeline {

    private DemoPipeline() {
    }

    public static int execute(String[] args, PrintStream out) {
        String batch = "DEMO-001";
        Path samples = null;
        Path outDir = Paths.get("out", "demo");
        Path stateDb = null;
        Path auditDb = null;
        Path logDir = null;
        Path receiptOut = null;
        String reviewer = "放射科医师甲";
        String modelName = "CT 肺结节 AI";
        String modelVersion = "v3.2";
        Integer planned = null;
        double toleranceMm = 1.0;

        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--batch" -> batch = require(args, ++i, arg, out);
                case "--samples" -> samples = Paths.get(require(args, ++i, arg, out));
                case "--out" -> outDir = Paths.get(require(args, ++i, arg, out));
                case "--state-db" -> stateDb = Paths.get(require(args, ++i, arg, out));
                case "--audit-db" -> auditDb = Paths.get(require(args, ++i, arg, out));
                case "--log-dir" -> logDir = Paths.get(require(args, ++i, arg, out));
                case "--receipt-out" -> receiptOut = Paths.get(require(args, ++i, arg, out));
                case "--reviewer" -> reviewer = require(args, ++i, arg, out);
                case "--model-name" -> modelName = require(args, ++i, arg, out);
                case "--model-version" -> modelVersion = require(args, ++i, arg, out);
                case "--planned" -> {
                    try {
                        planned = Integer.valueOf(require(args, ++i, arg, out));
                    } catch (NumberFormatException e) {
                        out.println("--planned 需要一个非负整数");
                        return 2;
                    }
                }
                case "--size-tolerance-mm" -> {
                    try {
                        toleranceMm = Double.parseDouble(require(args, ++i, arg, out));
                    } catch (NumberFormatException e) {
                        out.println("--size-tolerance-mm 需要一个数字");
                        return 2;
                    }
                }
                default -> {
                    out.println("未知参数：" + arg);
                    return 2;
                }
            }
        }

        if (samples == null) {
            out.println("缺少 --samples");
            return 2;
        }
        if (stateDb == null) {
            stateDb = outDir.resolve("state.db");
        }
        if (auditDb == null) {
            auditDb = outDir.resolve("audit.db");
        }
        if (logDir == null) {
            logDir = outDir.resolve("logs");
        }
        if (receiptOut == null) {
            receiptOut = outDir.resolve("writeback-receipts.jsonl");
        }

        try {
            Files.createDirectories(outDir);
            Files.createDirectories(logDir);

            SiteSynonyms synonyms = SiteSynonyms.loadDefault();
            List<ReportTextParser.ReportExam> reportExams = new ArrayList<>();
            List<AiAnnotation> annotations = new ArrayList<>();
            Map<String, String> deliveryInfo = new LinkedHashMap<>();
            try (Stream<Path> files = Files.list(samples)) {
                for (Path p : files.filter(Files::isRegularFile).sorted().toList()) {
                    String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (lower.endsWith(".txt")) {
                        reportExams.addAll(ReportTextParser.parse(p, synonyms));
                    } else if (lower.endsWith(".csv")) {
                        CsvAnnotationParser.Delivery d = CsvAnnotationParser.parse(p, synonyms);
                        annotations.addAll(d.annotations());
                        deliveryInfo.put(p.getFileName().toString(), d.encoding());
                    } else if (lower.endsWith(".json") && !lower.equals("manifest.json")) {
                        JsonAnnotationParser.Delivery d = JsonAnnotationParser.parse(p, synonyms);
                        annotations.addAll(d.annotations());
                        deliveryInfo.put(p.getFileName().toString(), d.encoding());
                    }
                }
            }
            if (reportExams.isEmpty() || annotations.isEmpty()) {
                out.println("样例不足：需至少一份报告正文与一份厂商标注清单");
                return 1;
            }

            LinkedHashSet<String> examNos = new LinkedHashSet<>();
            for (ReportTextParser.ReportExam e : reportExams) {
                examNos.add(e.examNo());
            }
            for (AiAnnotation a : annotations) {
                examNos.add(a.examNo());
            }
            int plannedCount = planned == null ? examNos.size() : planned;
            List<CriticalValueRule> rules = CriticalValueRules.loadDefault();
            List<Verdict> verdicts = new VerdictEngine(toleranceMm, rules)
                    .compare(batch, reportExams, annotations);
            BatchMetrics metrics = new MetricsEngine().calculate(batch,
                    PlannedDenominator.fromOrder(plannedCount, batch),
                    verdicts, List.of(), Map.of());

            // 1) 批次与草稿落状态库
            try (StateStore store = new StateStore("jdbc:sqlite:" + stateDb)) {
                int schema = store.migrate();
                BatchStateMachine machine = new BatchStateMachine(store);
                store.createBatch(batch, modelName, modelVersion, plannedCount);
                for (String examNo : examNos) {
                    store.saveExam(batch, examNo, null, null, BatchState.FETCHED);
                }
                for (Verdict v : verdicts) {
                    store.saveVerdict(v.verdictId(), batch, v.examNo(), v.overall().name(),
                            String.join("、", v.ruleIds()),
                            v.reportEvidence() == null ? "" : v.reportEvidence(),
                            v.aiEvidence() == null ? "" : v.aiEvidence(),
                            BatchState.DRAFT);
                }
                machine.advance(batch, BatchState.FETCHED, "取数适配层",
                        "报告 " + reportExams.size() + " 条、标注 " + annotations.size() + " 条");
                machine.advance(batch, BatchState.DRAFT, "对拍内核", metrics.evaluationLine());
                machine.advance(batch, BatchState.PENDING_REVIEW, "对拍内核", "结论落草稿，待人工确认");
                out.println("DEMO_STAGE schema=v" + schema + " state=" + store.stateOf(batch)
                        + " verdicts=" + verdicts.size());

                // 2) 出评估表（草稿态）
                AssessmentTableExporter.ExportResult draft = AssessmentTableExporter.export(
                        outDir, batch, modelVersion, metrics, verdicts, "");
                out.println("DEMO_DRAFT_TABLE xlsx=" + draft.xlsx().getFileName()
                        + " csv=" + draft.csv().getFileName() + " rows=" + draft.dataRows());

                // 3) 人工确认闸门：批量确认遇需人工判定项时必须拒绝；逐条确认一致项，
                //    其余草稿维持未确认状态并被写回闸门拦截。
                ReviewGate gate = new ReviewGate(store);
                try {
                    gate.batchConfirmConsistent(batch, reviewer);
                    out.println("DEMO_BATCH_CONFIRM_OK");
                } catch (IllegalStateException refused) {
                    out.println("DEMO_BATCH_CONFIRM_REFUSED reason=" + refused.getMessage());
                }
                int confirmed = 0;
                int blockedCount = 0;
                for (String id : store.verdictIdsOf(batch)) {
                    if (OverallVerdict.CONSISTENT.name().equals(store.overallOf(id))) {
                        gate.confirm(id, reviewer);
                        confirmed++;
                    } else if ("DRAFT".equals(store.reviewStatusOf(id))) {
                        try {
                            gate.assertWriteBackAllowed(id);
                            throw new IllegalStateException("草稿未被闸门拦截：" + id);
                        } catch (IllegalStateException expected) {
                            if (blockedCount == 0) {
                                out.println("DEMO_GATE_BLOCKED verdict=" + id + " reason=未确认草稿");
                            }
                            blockedCount++;
                        }
                    }
                }
                machine.advance(batch, BatchState.CONFIRMED, reviewer,
                        "人工确认一致项 " + confirmed + " 条；未确认草稿 " + blockedCount + " 条被拦截");

                // 4) 出带确认人的正式评估表
                AssessmentTableExporter.ExportResult finalTable = AssessmentTableExporter.export(
                        outDir, batch, modelVersion, metrics, verdicts, reviewer);
                out.println("DEMO_FINAL_TABLE xlsx=" + finalTable.xlsx().getFileName()
                        + " csv=" + finalTable.csv().getFileName() + " reviewer=" + reviewer);

                // 5) 真实 HTTP 写回台账并拿回执号
                WritebackConfig config = WritebackConfig.fromEnv();
                WritebackOrchestrator orchestrator = new WritebackOrchestrator(store, config);
                Instant now = Instant.now();
                int denominator = Math.max(1, metrics.plannedCount());
                int numerator = Math.min(metrics.consistentCount(), denominator);
                int written = 0;
                List<String> receipts = new ArrayList<>();
                List<String> receiptLines = new ArrayList<>();
                LinkedHashSet<String> seenExams = new LinkedHashSet<>();
                for (String id : store.verdictIdsOf(batch)) {
                    if (!gate.canWriteBack(id)) {
                        continue;
                    }
                    String examNo = examOf(store, id);
                    if (examNo == null || examNo.isBlank() || !seenExams.add(examNo)) {
                        continue;
                    }
                    gate.assertWriteBackAllowed(id);
                    WritebackRecord record = WritebackRecord.of(batch, modelName, modelVersion,
                            examNo, "CONSISTENT", store.basisOfVerdict(id),
                            numerator, denominator, reviewer, now.toString());
                    WritebackOrchestrator.Outcome outcome = orchestrator.execute(record);
                    if (!outcome.writtenBack()) {
                        out.println("DEMO_WRITEBACK_PENDING exam=" + examNo
                                + " error=" + outcome.errorCode());
                        return 1;
                    }
                    written++;
                    receipts.add(outcome.receiptNo());
                    receiptLines.add("{\"batch_id\":" + json(batch)
                            + ",\"exam_no\":" + json(examNo)
                            + ",\"receipt_no\":" + json(outcome.receiptNo())
                            + ",\"idempotency_key\":" + json(record.idempotencyKey())
                            + ",\"attempts\":" + outcome.attempts() + "}");
                    out.println("DEMO_RECEIPT exam=" + examNo + " receipt=" + outcome.receiptNo());
                }
                Files.write(receiptOut, receiptLines, StandardCharsets.UTF_8);
                out.println("DEMO_WRITEBACK written=" + written + " receipts=" + receiptOut.getFileName());
                out.println(orchestrator.summaryLine(batch));

                // 6) 结构化日志与运维审计
                Path structuredLog = logDir.resolve("structured.jsonl");
                Path summaryLog = logDir.resolve("batch-summary.log");
                StructuredLogger.log(structuredLog, "OBJECT_FETCH", batch, "", "",
                        "报告 " + reportExams.size() + " 条、标注 " + annotations.size() + " 条，"
                                + "编码 " + deliveryInfo);
                StructuredLogger.log(structuredLog, "BATCH_ASSESS", batch, "", "",
                        metrics.evaluationLine());
                StructuredLogger.log(structuredLog, "WRITE_BACK", batch, "", "",
                        "人工确认 " + confirmed + " 条，持回执号 " + String.join("、", receipts));
                StructuredLogger.BatchSummary summary = new StructuredLogger.BatchSummary(
                        batch, reportExams.size() + annotations.size(),
                        (int) verdicts.stream().filter(v -> v.overall().isComparable()).count(),
                        confirmed, metrics.rejectedCount() + metrics.notFetchedCount(),
                        metrics.needsReviewCount(), "WRITTEN_BACK");
                StructuredLogger.summary(summaryLog, summary);
                out.println(summary.line());

                try (AuditStore audit = new AuditStore("jdbc:sqlite:" + auditDb)) {
                    audit.record(AuditStore.AuditEvent.of(AuditStore.EVENT_OBJECT_FETCH,
                            AuditStore.SUCCESS, "取数适配层", batch, modelVersion,
                            reportExams.size() + annotations.size(), verdicts.size(),
                            "", "", 0, 0, "取数落盘"));
                    audit.record(AuditStore.AuditEvent.of(AuditStore.EVENT_BATCH_ASSESS,
                            AuditStore.SUCCESS, "对拍内核", batch, modelVersion,
                            reportExams.size() + annotations.size(), verdicts.size(),
                            reviewer, "", 0, 0, metrics.evaluationLine()));
                    audit.record(AuditStore.AuditEvent.of(AuditStore.EVENT_WRITE_BACK,
                            AuditStore.SUCCESS, reviewer, batch, modelVersion,
                            reportExams.size() + annotations.size(), verdicts.size(),
                            reviewer, String.join("、", receipts), 0, 0,
                            "已写回台账，回执 " + written + " 条"));
                }
                out.println("DEMO_OK batch=" + batch + " receipts=" + written
                        + " state_db=" + stateDb + " audit_db=" + auditDb);
                return 0;
            }
        } catch (SQLException e) {
            out.println("DEMO_ERROR SQL: " + e.getMessage());
            return 1;
        } catch (IOException e) {
            out.println("DEMO_ERROR IO: " + e.getMessage());
            return 1;
        } catch (RuntimeException e) {
            out.println("DEMO_ERROR " + e.getClass().getSimpleName() + ": " + e.getMessage());
            return 1;
        }
    }

    private static String examOf(StateStore store, String verdictId) throws SQLException {
        return store.examNoOfVerdict(verdictId);
    }

    private static String require(String[] args, int index, String option, PrintStream out) {
        if (index >= args.length) {
            out.println(option + " 需要一个值");
            return "";
        }
        return args[index];
    }

    private static String json(String s) {
        if (s == null) {
            return "\"\"";
        }
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r") + "\"";
    }
}

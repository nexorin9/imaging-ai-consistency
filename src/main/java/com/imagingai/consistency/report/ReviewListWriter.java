package com.imagingai.consistency.report;

import com.imagingai.consistency.compare.RejectReason;
import com.imagingai.consistency.compare.RejectionClassifier;
import com.imagingai.consistency.compare.UnresolvableCategory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 每批两份人工清单：
 * <ul>
 *   <li>{@code review-queue.csv}：逐条列原因码、说明、原文锚点，供群卡逐条处理；</li>
 *   <li>{@code unresolvable.csv}：口径冲突 / 字段缺失 / 需临床判断 三类单列，不混入一致率。</li>
 * </ul>
 */
public final class ReviewListWriter {

    private ReviewListWriter() {
    }

    public static List<Path> write(Path outDir, String batchId,
                                   List<RejectionClassifier.Rejection> rejections) throws IOException {
        Files.createDirectories(outDir);
        Path queue = outDir.resolve("review-queue.csv");
        Path unresolvable = outDir.resolve("unresolvable.csv");

        StringBuilder q = new StringBuilder("\uFEFF");
        q.append("batch_id,verdict_id,reason_code,reason_label,verdict,note,anchor,raw_text\r\n");
        StringBuilder u = new StringBuilder("\uFEFF");
        u.append("batch_id,category,reason_code,reason_label,note,anchor\r\n");

        for (RejectionClassifier.Rejection r : rejections) {
            String b = r.batchId() == null ? batchId : r.batchId();
            RejectReason reason = r.reason();
            q.append(csvRow(b, r.verdictId(), reason.code(), reason.label(), reason.overall().label(),
                    r.note(), r.anchorRef(), r.rawText()));
            u.append(csvRow(b, reason.category().label(), reason.code(), reason.label(),
                    r.note(), r.anchorRef()));
        }
        // 三类口径即使本批为空也各占一行，避免评审方误以为清单漏出。
        for (UnresolvableCategory category : UnresolvableCategory.values()) {
            boolean present = rejections.stream()
                    .anyMatch(r -> r.reason().category() == category);
            if (!present) {
                u.append(csvRow(batchId, category.label(), "", "", "本批无此类", "-"));
            }
        }

        Files.writeString(queue, q.toString(), StandardCharsets.UTF_8);
        Files.writeString(unresolvable, u.toString(), StandardCharsets.UTF_8);
        return List.of(queue, unresolvable);
    }

    private static String csvRow(String... cells) {
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) {
                line.append(',');
            }
            line.append(VerdictCsvWriter.escape(cells[i]));
        }
        return line.append("\r\n").toString();
    }
}

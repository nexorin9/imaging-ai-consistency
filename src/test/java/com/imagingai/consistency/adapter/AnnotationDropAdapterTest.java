package com.imagingai.consistency.adapter;

import com.imagingai.consistency.model.AiAnnotation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 厂商标注清单适配器：UTF-8 / GB18030 / 缺列 / 空行脏行 / 空目录五类断言。 */
class AnnotationDropAdapterTest {

    @TempDir
    Path temp;

    private static final String HEADER = "exam_no,model_version,delivery_batch,site_text,size_value,size_unit,quantity\n";

    @Test
    void utf8FileParsesNestedDirectoryAndKeepsTraceFields() throws Exception {
        Path dir = temp.resolve("drop");
        Files.createDirectories(dir.resolve("BATCH-01"));
        Files.writeString(dir.resolve("BATCH-01/ai-BATCH-01.csv"), HEADER
                + "EXAM-0001,v3.2,BATCH-01,右下肺,8.2,mm,1\n", StandardCharsets.UTF_8);
        FetchResult<AiAnnotation> result = new AnnotationDropAdapter(dir).fetch(new FetchQuery(
                "B-1", dir, Map.of("delivery_batch", "BATCH-01")));
        assertEquals(1, result.records().size());
        AiAnnotation a = result.records().get(0);
        assertEquals("EXAM-0001", a.examNo());
        assertEquals("v3.2", a.modelVersion());
        assertEquals("BATCH-01", a.deliveryBatch());
        assertEquals("右下肺", a.siteText());
        assertEquals(8.2, a.sizeValue());
        assertTrue(result.dirty().isEmpty(), () -> "dirty=" + result.dirty());
        assertTrue(Files.readString(dir.resolve("reports/dirty-rows.md")).contains("编码探测：UTF-8"));
    }

    @Test
    void gb18030FileDecodesChineseCorrectly() throws Exception {
        Path dir = temp.resolve("gbk");
        Files.createDirectories(dir);
        byte[] bytes = (HEADER + "EXAM-0002,v3.2,BATCH-02,右肺下叶,12,mm,2\n")
                .getBytes(java.nio.charset.Charset.forName("GB18030"));
        Files.write(dir.resolve("vendor-BATCH-02.csv"), bytes);
        FetchResult<AiAnnotation> result = new AnnotationDropAdapter(dir).fetch(new FetchQuery(
                "B-1", dir, Map.of("delivery_batch", "BATCH-02")));
        assertEquals(1, result.records().size());
        assertEquals("右肺下叶", result.records().get(0).siteText());
        assertTrue(Files.readString(dir.resolve("reports/dirty-rows.md")).contains("GB18030"));
    }

    @Test
    void missingRequiredColumnFailsWithStableCode() throws Exception {
        Path dir = temp.resolve("missing-col");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("ai-BATCH-03.csv"),
                "exam_no,model_version,site_text,size_value,size_unit,quantity\n"
                        + "EXAM-0003,v3.2,右下肺,8.2,mm,1\n", StandardCharsets.UTF_8);
        FetchException ex = assertThrows(FetchException.class, () -> new AnnotationDropAdapter(dir).fetch(
                new FetchQuery("B-1", dir, Map.of("delivery_batch", "BATCH-03"))));
        assertEquals("ANNOTATION_MISSING_COLUMN", ex.errorCode());
        assertTrue(ex.getMessage().contains("deliveryBatch"));
    }

    @Test
    void blankAndDirtyRowsAreIsolatedWithoutInterruptingBatch() throws Exception {
        Path dir = temp.resolve("dirty");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("ai-BATCH-04.csv"), HEADER
                + "\n"
                + "EXAM-0004,v3.2,BATCH-04,右下肺,8.2,mm,abc\n"
                + "EXAM-0005,v3.2,BATCH-04,右下肺,8.2,mm,1\n"
                + ",v3.2,BATCH-04,右下肺,8.2,mm,1\n", StandardCharsets.UTF_8);
        FetchResult<AiAnnotation> result = new AnnotationDropAdapter(dir).fetch(new FetchQuery(
                "B-1", dir, Map.of("delivery_batch", "BATCH-04")));
        assertEquals(1, result.records().size());
        assertEquals("EXAM-0005", result.records().get(0).examNo());
        assertEquals(2, result.dirty().size());
        assertTrue(result.dirty().stream().anyMatch(s -> s.contains("数量列非数字")));
        String md = Files.readString(dir.resolve("reports/dirty-rows.md"));
        assertTrue(md.contains("脏行数：2"));
        assertTrue(md.contains("不中断整批"));
    }

    @Test
    void undecodableFileMarksEveryLineBadEncodingWithoutInterrupting() throws Exception {
        Path dir = temp.resolve("bad-encoding");
        Files.createDirectories(dir);
        Files.write(dir.resolve("ai-BATCH-05.csv"), new byte[] {(byte) 0xFF, (byte) 0xFE, 0x0A, (byte) 0xFF});
        FetchResult<AiAnnotation> result = new AnnotationDropAdapter(dir).fetch(new FetchQuery(
                "B-1", dir, Map.of("delivery_batch", "BATCH-05")));
        assertTrue(result.records().isEmpty());
        assertEquals(2, result.dirty().size());
        assertTrue(result.dirty().stream().allMatch(s -> s.contains("ANNOTATION_BAD_ENCODING")));
        assertTrue(Files.readString(dir.resolve("reports/dirty-rows.md")).contains("ANNOTATION_BAD_ENCODING"));
    }

    @Test
    void emptyDirectoryReportsNoDeliveryExplicitly() throws Exception {
        Path dir = temp.resolve("empty");
        Files.createDirectories(dir);
        FetchException ex = assertThrows(FetchException.class, () -> new AnnotationDropAdapter(dir).fetch(
                new FetchQuery("B-1", dir, Map.of("delivery_batch", "BATCH-99"))));
        assertEquals("ANNOTATION_NO_DELIVERY", ex.errorCode());
        assertTrue(ex.getMessage().contains("该批次无标注交付"));
    }
}

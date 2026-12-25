package com.imagingai.consistency.parse;

import com.imagingai.consistency.attrtree.Attributes;
import com.imagingai.consistency.attrtree.DicomJsonParser;
import com.imagingai.consistency.model.AiAnnotation;
import com.imagingai.consistency.sr.SrContentExtractor;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** AI 标注→finding 六类断言：JSON / CSV / 同检查多行聚合 / GB18030 / 脏行 / 缺 model_version。 */
class AnnotationFindingTest {

    private static final Charset GB18030 = Charset.forName("GB18030");
    private static final SiteSynonyms SYN = SiteSynonyms.loadDefault();

    @Test
    void JSON解析() throws Exception {
        String json = """
                {"model_version":"v3.2","delivery_batch":"<EXAMPLE_LOT>","annotations":[
                  {"exam_no":"EXAM-J1","site_text":"右下肺","size_value":8.2,"size_unit":"mm","quantity":1},
                  {"exam_no":"EXAM-J2","site_text":"左肺上叶","size_value":"6.0","size_unit":"mm","quantity":"2"}
                ]}
                """;
        JsonAnnotationParser.Delivery d = JsonAnnotationParser.parse("a.json", json.getBytes(StandardCharsets.UTF_8), SYN);
        assertEquals(2, d.annotations().size());
        assertEquals("EXAM-J1", d.annotations().get(0).examNo());
        assertEquals(8.2, d.annotations().get(0).sizeValue());
        assertEquals(2, d.annotations().get(1).quantity().intValue(), "字符串数量 '2' 应转数值");
        assertEquals("v3.2", d.annotations().get(0).modelVersion(), "顶层 model_version 下沉到每条");
    }

    @Test
    void CSV解析() throws Exception {
        String csv = "检查号,模型版本,交付批次,部位,尺寸数值,尺寸单位,数量\n"
                + "EXAM-C1,v3.2,<EXAMPLE_LOT>,右下肺,8.2,mm,1\n";
        CsvAnnotationParser.Delivery d = CsvAnnotationParser.parse("a.csv", csv.getBytes(StandardCharsets.UTF_8), SYN);
        assertEquals(1, d.annotations().size());
        assertEquals("右下肺", d.annotations().get(0).siteText());
        assertTrue(d.annotations().get(0).siteRecognized());
    }

    @Test
    void 同检查多行聚合数量累加() {
        AiAnnotation a1 = ann("EXAM-A", "右下肺", 1, "T-D4003");
        AiAnnotation a2 = ann("EXAM-A", "右下肺", 2, "T-D4003");
        AiAnnotation other = ann("EXAM-A", "左下肺", 1, "T-D4006");
        List<AiAnnotation> merged = AnnotationAggregator.aggregate(List.of(a1, a2, other));
        assertEquals(2, merged.size(), "同一检查同一部位两行合并，另一部位独立");
        AiAnnotation right = merged.stream().filter(x -> "T-D4003".equals(x.siteCode())).findFirst().orElseThrow();
        assertEquals(3, right.quantity().intValue(), "quantity 累加 1+2=3，不覆盖");
        assertFalse(right.quantityIndeterminate());
    }

    @Test
    void 聚合时任一行数量不可确定则整体不可确定() {
        AiAnnotation a1 = ann("EXAM-A", "右下肺", 1, "T-D4003");
        AiAnnotation a2 = new AiAnnotation("EXAM-A", "v3.2", "<EXAMPLE_LOT>", "右下肺", "T-D4003",
                true, 9.0, "mm", null, true, "多行", new com.imagingai.consistency.model.Anchor("csv", 4, 0, 4), "");
        List<AiAnnotation> merged = AnnotationAggregator.aggregate(List.of(a1, a2));
        assertEquals(1, merged.size());
        assertTrue(merged.get(0).quantityIndeterminate(), "一行多发 → 聚合后数量不可确定，不假装算出确定值");
        assertEquals(null, merged.get(0).quantity());
    }

    @Test
    void GB18030中文部位正确读出() throws Exception {
        String csv = "检查号,模型版本,交付批次,部位,尺寸数值,尺寸单位,数量\n"
                + "EXAM-G1,v3.2,<EXAMPLE_LOT>,右下肺,8.2,mm,1\n";
        CsvAnnotationParser.Delivery d = CsvAnnotationParser.parse("a.csv", csv.getBytes(GB18030), SYN);
        assertEquals("GB18030", d.encoding());
        assertEquals("右下肺", d.annotations().get(0).siteText());
        assertEquals("T-D4003", d.annotations().get(0).siteCode());
    }

    @Test
    void 脏行与缺model_version被隔离() throws Exception {
        String csv = String.join("\n",
                "检查号,模型版本,交付批次,部位,尺寸数值,尺寸单位,数量",
                "EXAM-OK,v3.2,<EXAMPLE_LOT>,右下肺,8.2,mm,1",
                "EXAM-BAD1,,<EXAMPLE_LOT>,右下肺,5.0,mm,1",
                "EXAM-BAD2,v3.2,<EXAMPLE_LOT>,右下肺,abc,mm,1",
                "EXAM-BAD3,v3.2,<EXAMPLE_LOT>,右下肺,5.0,mm,待定");
        CsvAnnotationParser.Delivery d = CsvAnnotationParser.parse("a.csv", csv.getBytes(StandardCharsets.UTF_8), SYN);
        assertEquals(1, d.annotations().size(), "只有一行可用");
        assertEquals(3, d.dirtyRows().size(), "缺model_version/尺寸非数字/数量非数字 三行脏行");
        assertTrue(d.dirtyRows().stream().anyMatch(r -> r.reason().contains("缺模型版本")));
        assertTrue(d.dirtyRows().stream().anyMatch(r -> r.reason().contains("尺寸数值非数字")));
        assertTrue(d.dirtyRows().stream().anyMatch(r -> r.reason().contains("数量列非数字")));
    }

    @Test
    void SR标注第二条路产出同一结构() throws Exception {
        String srJson = """
                {"0040A040":{"vr":"SQ","Value":[
                  {"0040A043":{"vr":"SQ","Value":[{"00081140":{"vr":"CS","Value":["373098009"]}}]},
                   "0040A160":{"vr":"UT","Value":["右下肺见结节"]}},
                  {"0040A043":{"vr":"SQ","Value":[{"00081140":{"vr":"CS","Value":["363673000"]}}]},
                   "0040A30A":{"vr":"SQ","Value":[{"0040A30B":{"vr":"DS","Value":["8.2"]}},
                     {"0040A300":{"vr":"SQ","Value":[{"00081140":{"vr":"CS","Value":["mm"]}}]}}]}}
                ]}}
                """;
        Attributes tree = DicomJsonParser.parse(srJson);
        SrContentExtractor ex = new SrContentExtractor();
        var items = ex.extract(tree);
        List<AiAnnotation> anns = AnnotationAggregator.fromSr("EXAM-SR", "v3.2", "<EXAMPLE_LOT>", items);
        assertEquals(2, anns.size(), "SR 两条内容项（部位+尺寸）→ 两条标注");
        assertTrue(anns.stream().anyMatch(a -> a.note().contains("slot=尺寸")), "SR 提取槽写入附注可追溯");
        AiAnnotation sizeAnn = anns.stream().filter(a -> a.sizeValue() != null).findFirst().orElseThrow();
        assertEquals(8.2, sizeAnn.sizeValue());
        assertEquals("mm", sizeAnn.sizeUnit());
        assertEquals("v3.2", sizeAnn.modelVersion());
        assertEquals("<EXAMPLE_LOT>", sizeAnn.deliveryBatch());
    }

    private static AiAnnotation ann(String exam, String site, int qty, String code) {
        return new AiAnnotation(exam, "v3.2", "<EXAMPLE_LOT>", site, code, true,
                8.2, "mm", qty, false, site,
                new com.imagingai.consistency.model.Anchor("csv", 1, 0, site.length()), "");
    }
}

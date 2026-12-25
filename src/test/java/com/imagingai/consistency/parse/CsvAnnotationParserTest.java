package com.imagingai.consistency.parse;

import com.imagingai.consistency.model.AiAnnotation;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 厂商标注清单解析：真实交付形态（GB18030 / 多表头 / 空行 / 缺列 / 脏行）。 */
class CsvAnnotationParserTest {

    private static final Charset GB18030 = Charset.forName("GB18030");

    private static final String DELIVERY = String.join("\n",
            "模型标注交付清单（示例交付）",
            "检查号,模型版本,交付批次,部位,尺寸数值,尺寸单位,数量",
            "EXAM-0001,v3.2,<EXAMPLE_LOT>,右下肺,8.2,mm,1",
            "",
            "EXAM-0002,v3.2,<EXAMPLE_LOT>,右肺下叶,13.6,mm,1",
            "EXAM-0002,v3.2,<EXAMPLE_LOT>,左肺上叶,6.0,mm",
            "EXAM-0003,v3.2,<EXAMPLE_LOT>,双肺散在,3.0,mm,多发",
            "EXAM-0006,v3.2,<EXAMPLE_LOT>,右肺下叶,4.0,mm,待定",
            "EXAM-0007,,<EXAMPLE_LOT>,右下肺,5.0,mm,1");

    @Test
    void 编码探测回退到gb18030() throws Exception {
        byte[] bytes = DELIVERY.getBytes(GB18030);
        CsvAnnotationParser.Delivery delivery = CsvAnnotationParser.parse(
                "vendor-ai-annotations-GB18030.csv", bytes, SiteSynonyms.loadDefault());

        assertEquals("GB18030", delivery.encoding());
        assertEquals(1, delivery.preambleLines(), "表头前的交付说明行应被识别为前言");
        assertEquals(1, delivery.blankLines(), "空行应被计数而不是当成数据行");
    }

    @Test
    void 解析出可对拍的标注并带行号锚点() throws Exception {
        CsvAnnotationParser.Delivery delivery = CsvAnnotationParser.parse(
                "vendor-ai-annotations-GB18030.csv", DELIVERY.getBytes(GB18030), SiteSynonyms.loadDefault());

        // EXAM-0001 / EXAM-0002-右肺下叶 / EXAM-0003 / EXAM-0006 数量列非法 → 脏行
        // EXAM-0002-左肺上叶 缺列 → 仍可解析，数量不可确定
        // EXAM-0007 缺模型版本 → 脏行
        assertEquals(4, delivery.annotations().size());
        assertEquals(2, delivery.dirtyRows().size());

        AiAnnotation first = delivery.annotations().get(0);
        assertEquals("EXAM-0001", first.examNo());
        assertEquals("v3.2", first.modelVersion());
        assertEquals("<EXAMPLE_LOT>", first.deliveryBatch());
        assertEquals("右下肺", first.siteText());
        assertTrue(first.siteRecognized());
        assertNotNull(first.siteCode());
        assertEquals(8.2, first.sizeValue().doubleValue());
        assertEquals("mm", first.sizeUnit());
        assertEquals(1, first.quantity().intValue());
        assertEquals(3, first.anchor().line(), "锚点行号指回样例文件第 3 行");
        assertEquals("vendor-ai-annotations-GB18030.csv", first.anchor().source());
    }

    @Test
    void 缺列与脏行分别落到不可确定与脏行清单() throws Exception {
        CsvAnnotationParser.Delivery delivery = CsvAnnotationParser.parse(
                "vendor-ai-annotations-GB18030.csv", DELIVERY.getBytes(GB18030), SiteSynonyms.loadDefault());

        AiAnnotation missingColumn = delivery.annotations().stream()
                .filter(a -> a.examNo().equals("EXAM-0002") && a.siteText().equals("左肺上叶"))
                .findFirst().orElseThrow();
        assertTrue(missingColumn.quantityIndeterminate(), "缺列时数量按不可确定处理，不补 0");
        assertNull(missingColumn.quantity());
        assertTrue(missingColumn.note().contains("缺"), "附注写明缺列：" + missingColumn.note());

        AiAnnotation multi = delivery.annotations().stream()
                .filter(a -> a.examNo().equals("EXAM-0003"))
                .findFirst().orElseThrow();
        assertTrue(multi.quantityIndeterminate(), "「多发」按数量不可确定处理");

        assertTrue(delivery.dirtyRows().stream().anyMatch(d -> d.reason().contains("数量列非数字")));
        assertTrue(delivery.dirtyRows().stream().anyMatch(d -> d.reason().contains("缺模型版本")));
    }

    @Test
    void utf8编码走utf8分支() throws Exception {
        String utf8 = "检查号,模型版本,交付批次,部位,尺寸数值,尺寸单位,数量\n"
                + "EXAM-0001,v3.2,<EXAMPLE_LOT>,右下肺,8.2,mm,1\n";
        CsvAnnotationParser.Delivery delivery = CsvAnnotationParser.parse(
                "a.csv", utf8.getBytes(StandardCharsets.UTF_8), SiteSynonyms.loadDefault());
        assertEquals("UTF-8", delivery.encoding());
        assertEquals(1, delivery.annotations().size());
    }

    @Test
    void 没有表头时显式报错() {
        assertThrowsIo(() -> CsvAnnotationParser.parse(
                "a.csv", "随便一行\n".getBytes(StandardCharsets.UTF_8), SiteSynonyms.loadDefault()));
    }

    private static void assertNull(Object value) {
        org.junit.jupiter.api.Assertions.assertNull(value);
    }

    private static void assertThrowsIo(org.junit.jupiter.api.function.Executable executable) {
        org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, executable);
    }
}

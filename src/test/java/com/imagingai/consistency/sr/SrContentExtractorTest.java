package com.imagingai.consistency.sr;

import com.imagingai.consistency.attrtree.Attributes;
import com.imagingai.consistency.attrtree.DicomJsonParser;
import com.imagingai.consistency.attrtree.FetchLog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SR 内容提取五类断言：文本 / 测量值+单位 / 概念码命中 / 未命中回退命中 / 未命中回退落空。 */
class SrContentExtractorTest {

    /** 含概念码命中的文本项 + 测量值项 + 无概念码纯文本项 + 无法归类的项。 */
    private static final String SR_JSON = """
            {
              "0040A040": {"vr": "SQ", "Value": [
                {
                  "0040A043": {"vr": "SQ", "Value": [
                    {"00081140": {"vr": "CS", "Value": ["373098009"]}}
                  ]},
                  "0040A160": {"vr": "UT", "Value": ["右下肺结节"]}
                },
                {
                  "0040A043": {"vr": "SQ", "Value": [
                    {"00081140": {"vr": "CS", "Value": ["363673000"]}}
                  ]},
                  "0040A30A": {"vr": "SQ", "Value": [
                    {
                      "0040A30B": {"vr": "DS", "Value": ["8.2"]},
                      "0040A300": {"vr": "SQ", "Value": [
                        {"00081140": {"vr": "CS", "Value": ["mm"]}}
                      ]}
                    }
                  ]}
                },
                {
                  "0040A160": {"vr": "UT", "Value": ["双肺多发小结节，约 3mm"]}
                },
                {
                  "0040A160": {"vr": "UT", "Value": ["边界清楚"]}
                }
              ]}
            }
            """;

    @Test
    void 文本内容提取() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        SrContentExtractor ex = new SrContentExtractor();
        List<SrContentExtractor.ExtractedItem> items = ex.extract(a);
        assertEquals("右下肺结节", items.get(0).text());
        assertNotNull(items.get(0).conceptCode());
        assertEquals("373098009", items.get(0).conceptCode());
    }

    @Test
    void 测量值与单位提取() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        SrContentExtractor ex = new SrContentExtractor();
        List<SrContentExtractor.ExtractedItem> items = ex.extract(a);
        SrContentExtractor.ExtractedItem measurement = items.stream()
                .filter(i -> i.numericValue() != null).findFirst().orElseThrow();
        assertEquals(8.2, measurement.numericValue());
        assertEquals("mm", measurement.unit());
        assertEquals("尺寸", measurement.slot());
        assertEquals(1, ex.summary().measurementItems());
    }

    @Test
    void 概念码映射命中() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        SrContentExtractor ex = new SrContentExtractor();
        ex.extract(a);
        assertEquals(2, ex.summary().conceptHits(), "373098009→部位、363673000→尺寸 两份概念码命中");
    }

    @Test
    void 未命中回退命中按文本关键词归槽() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        SrContentExtractor ex = new SrContentExtractor();
        List<SrContentExtractor.ExtractedItem> items = ex.extract(a);
        SrContentExtractor.ExtractedItem fallback = items.stream()
                .filter(SrContentExtractor.ExtractedItem::fallbackHit).findFirst().orElseThrow();
        assertEquals("尺寸", fallback.slot(), "文本含 3mm → 回退判尺寸");
        assertNull(fallback.conceptCode());
        assertEquals("双肺多发小结节，约 3mm", fallback.text());
        assertTrue(ex.summary().fallbackHits() >= 1);
        assertTrue(ex.summary().line().contains("fallback_hits="));
    }

    @Test
    void 未命中回退落空计数不静默丢弃() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        FetchLog log = new FetchLog();
        SrContentExtractor ex = new SrContentExtractor(SrContentExtractor.loadConceptSlots(), log);
        List<SrContentExtractor.ExtractedItem> items = ex.extract(a);
        // 「边界清楚」无概念码、文本关键词无法归槽 → 回退落空，但仍作为一条 item 进产物（不丢弃）
        assertTrue(items.stream().anyMatch(i -> "边界清楚".equals(i.text()) && i.slot() == null),
                "回退落空的内容仍进产物，slot=null 供上层判需人工");
        assertTrue(ex.summary().fallbackMisses() >= 1, "回退落空计数进摘要: " + ex.summary().line());
    }
}

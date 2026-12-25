package com.imagingai.consistency.attrtree;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 属性路径选择器四类断言：嵌套路径 / 缺路径返回默认值 / item 越界 / 类型不符。 */
class AttributeSelectorTest {

    private static final String SR_JSON = """
            {
              "0020000D": {"vr": "UI", "Value": ["1.2.3"]},
              "0040A040": {"vr": "SQ", "Value": [
                {
                  "0040A043": {"vr": "SQ", "Value": [
                    {"00081140": {"vr": "CS", "Value": ["373098009"]}}
                  ]},
                  "0040A160": {"vr": "UT", "Value": ["右下肺结节"]},
                  "0040A30A": {"vr": "SQ", "Value": [
                    {"0040A30B": {"vr": "DS", "Value": ["8.2"]}}
                  ]}
                }
              ]},
              "00080008": {"vr": "CS", "Value": ["AXIAL", "SAGITTAL"]}
            }
            """;

    @Test
    void 嵌套路径取值() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        FetchLog log = new FetchLog();
        AttributeSelector sel = new AttributeSelector("0040A160",
                List.of(new AttributeSelector.ItemPointer("0040A040", 0)), log);
        assertEquals("右下肺结节", sel.selectStringValue(a, 0, "DEF"));
        assertEquals(0, log.size(), "命中不应登记未取数");

        // valueOf(XPath) 反解 + 下钻
        AttributeSelector viaPath = AttributeSelector.valueOf(
                "DicomAttribute[@tag=\"0040A040\"]/Item[@number=\"1\"]/DicomAttribute[@tag=\"0040A043\"]"
                        + "/Item[@number=\"1\"]/DicomAttribute[@tag=\"00081140\"]", log);
        assertEquals("373098009", viaPath.selectStringValue(a, 0, "DEF"));
    }

    @Test
    void 缺路径返回默认值并登记原因码不中断() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        FetchLog log = new FetchLog();
        // 构造一个缺 0040A160 的 SR item：路径指向 00081149（不存在）
        AttributeSelector sel = AttributeSelector.valueOf(
                "DicomAttribute[@tag=\"0040A040\"]/Item[@number=\"1\"]/DicomAttribute[@tag=\"0040A043\"]"
                        + "/Item[@number=\"1\"]/DicomAttribute[@tag=\"00081149\"]", log);
        assertEquals("DEF", sel.selectStringValue(a, 0, "DEF"), "缺路径返回默认值");
        assertEquals(1, log.countByReason().get(FetchLog.PATH_MISSING), "登记 PATH_MISSING 原因码");
        assertTrue(log.summary().contains("FETCH_PATH_MISSING=1"), "批跑摘要含缺字段计数: " + log.summary());

        // 简写 tag 缺路径
        AttributeSelector simple = AttributeSelector.valueOf("99999999", log);
        assertEquals("DEF", simple.selectStringValue(a, 0, "DEF"));
        assertEquals(2, log.countByReason().get(FetchLog.PATH_MISSING));
    }

    @Test
    void item序号越界返回默认值() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        FetchLog log = new FetchLog();
        AttributeSelector sel = AttributeSelector.valueOf(
                "DicomAttribute[@tag=\"0040A040\"]/Item[@number=\"5\"]/DicomAttribute[@tag=\"0040A160\"]", log);
        assertEquals("DEF", sel.selectStringValue(a, 0, "DEF"));
        assertEquals(1, log.countByReason().get(FetchLog.ITEM_OUT_OF_RANGE), "登记 item 越界");
    }

    @Test
    void 类型不符与多值序号越界返回默认值() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        FetchLog log = new FetchLog();
        // 类型不符：把 CS 字符串 tag 当数值路径取
        AttributeSelector wrongType = AttributeSelector.valueOf("00080008", log);
        assertNull(wrongType.selectDoubleValue(a, 0, null));
        assertEquals(1, log.countByReason().get(FetchLog.TYPE_MISMATCH), "登记类型不符");

        // 多值 tag 取值序号越界：00080008 有 2 值，取序号 5
        AttributeSelector oor = AttributeSelector.valueOf("00080008", log);
        assertEquals("DEF", oor.selectStringValue(a, 5, "DEF"));
        assertEquals(1, log.countByReason().get(FetchLog.INDEX_OUT_OF_RANGE), "登记值序号越界");

        // 正常数值路径应取到值
        AttributeSelector numeric = AttributeSelector.valueOf(
                "DicomAttribute[@tag=\"0040A040\"]/Item[@number=\"1\"]/DicomAttribute[@tag=\"0040A30A\"]"
                        + "/Item[@number=\"1\"]/DicomAttribute[@tag=\"0040A30B\"]", log);
        assertEquals(8.2, numeric.selectDoubleValue(a, 0, -1.0));
    }

    @Test
    void 批跑摘要按原因码分组计数() throws Exception {
        Attributes a = DicomJsonParser.parse(SR_JSON);
        FetchLog log = new FetchLog();
        AttributeSelector.valueOf("99999999", log).selectStringValue(a, 0, "D");
        AttributeSelector.valueOf("88888888", log).selectStringValue(a, 0, "D");
        AttributeSelector.valueOf("0040A040", log).selectStringValue(a, 0, "D"); // SQ 序列无字符串值，同样登记 PATH_MISSING
        assertEquals(3, log.countByReason().get(FetchLog.PATH_MISSING));
        assertEquals(3, log.size());
        assertTrue(log.summary().startsWith("FETCH_SUMMARY misses=3"));
    }
}

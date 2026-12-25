package com.imagingai.consistency.attrtree;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 属性树与 DICOM JSON 解析四类断言：多 tag 装载、嵌套序列装载、多值 tag、按 VR 归型，
 * 另加缺 tag 返回空集不抛错。
 */
class AttributesTest {

    /** 一份含 Study 级 tag + SR ContentSequence 嵌套 + 多值的 DICOM JSON（PS3.18 Annex F.2）。 */
    private static final String STUDY_JSON = """
            {
              "0020000D": {"vr": "UI", "Value": ["1.2.826.0.1.3680043.8.498.111"]},
              "0020000E": {"vr": "UI", "Value": ["1.2.826.0.1.3680043.8.498.222"]},
              "00080018": {"vr": "UI", "Value": ["1.2.826.0.1.3680043.8.498.333"]},
              "00200010": {"vr": "SH", "Value": ["STUDY-0001"]},
              "00080050": {"vr": "SH", "Value": ["ACC-0001"]},
              "00080020": {"vr": "DA", "Value": ["20261201"]},
              "00080060": {"vr": "CS", "Value": ["CT"]},
              "00080008": {"vr": "CS", "Value": ["AXIAL", "SERIES"]},
              "0040A040": {"vr": "SQ", "Value": [
                {
                  "0040A043": {"vr": "SQ", "Value": [
                    {"00081140": {"vr": "CS", "Value": ["373098009"]}}
                  ]},
                  "0040A160": {"vr": "UT", "Value": ["右下肺见类圆形结节影"]},
                  "0040A30A": {"vr": "SQ", "Value": [
                    {
                      "0040A300": {"vr": "SQ", "Value": [
                        {"00081140": {"vr": "CS", "Value": ["mm"]}}
                      ]},
                      "0040A30B": {"vr": "DS", "Value": ["8.2"]}
                    }
                  ]}
                },
                {
                  "0040A160": {"vr": "UT", "Value": ["右肺上叶小结节"]}
                }
              ]}
            }
            """;

    @Test
    void 多tag装载正确() throws Exception {
        Attributes a = DicomJsonParser.parse(STUDY_JSON);
        assertEquals("1.2.826.0.1.3680043.8.498.111", a.string("0020000D"));
        assertEquals("ACC-0001", a.string("00080050"));
        assertEquals("STUDY-0001", a.string("00200010"));
        assertEquals("CT", a.string("00080060"));
        assertTrue(a.contains("00080020"));
        assertEquals(9, a.size());
    }

    @Test
    void 嵌套序列可逐层下钻且保留item序号() throws Exception {
        Attributes a = DicomJsonParser.parse(STUDY_JSON);
        List<Attributes> content = a.items("0040A040");
        assertEquals(2, content.size(), "ContentSequence 应有 2 个 item");
        assertEquals("右下肺见类圆形结节影", content.get(0).string("0040A160"));
        assertEquals("右肺上叶小结节", content.get(1).string("0040A160"), "item 序号应保持");

        // 下钻：0040A040[0] → 0040A043[0] → 00081140
        Attributes concept = content.get(0).items("0040A043").get(0);
        assertEquals("373098009", concept.string("00081140"));

        Attributes measured = content.get(0).items("0040A30A").get(0);
        assertEquals("8.2", measured.string("0040A30B"));
        assertEquals("mm", measured.items("0040A300").get(0).string("00081140"));

        // nested() 快捷下钻取最后一层
        Attributes.Element viaNested = a.nested("0040A040", "0040A043", "00081140");
        assertNotNull(viaNested);
        assertEquals("373098009", viaNested.first());
    }

    @Test
    void 多值tag保留值列表() throws Exception {
        Attributes a = DicomJsonParser.parse(STUDY_JSON);
        assertEquals(List.of("AXIAL", "SERIES"), a.strings("00080008"));
        assertEquals("AXIAL", a.string("00080008"), "string() 取第 0 个");
    }

    @Test
    void 按VR归型与缺tag返回空集不抛错() throws Exception {
        Attributes a = DicomJsonParser.parse(STUDY_JSON);
        assertEquals("UI", a.vr("0020000D"), "UI 字符串 VR 归型");
        assertEquals("SQ", a.vr("0040A040"), "SQ 序列 VR 归型");
        assertNull(a.vr("0040A30B"), "测量值是嵌套 tag，顶层不应存在");

        Attributes measured = a.items("0040A040").get(0).items("0040A30A").get(0);
        assertEquals("DS", measured.vr("0040A30B"), "DS 数值 VR 归型（嵌套层）");
        assertEquals("8.2", measured.string("0040A30B"));

        // 缺 tag：返回空集 / null，不抛异常
        assertEquals(List.of(), a.strings("99999999"));
        assertNull(a.string("99999999"));
        assertNull(a.element("99999999"));
        assertEquals(List.of(), a.items("99999999"));
        assertFalse(a.contains("99999999"));
    }

    @Test
    void 小写与0x前缀tag归一() throws Exception {
        Attributes a = DicomJsonParser.parse(STUDY_JSON);
        assertEquals("ACC-0001", a.string("00080050"));
        assertEquals("ACC-0001", a.string("0x00080050"));
        assertEquals("ACC-0001", a.string("00080050"));
    }
}

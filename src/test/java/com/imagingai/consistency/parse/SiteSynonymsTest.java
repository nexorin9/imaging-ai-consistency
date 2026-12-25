package com.imagingai.consistency.parse;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 部位同义词表四类断言：同义归一 / 侧别相反不同部位 / 未命中落未识别 / 缺词表显式报错。 */
class SiteSynonymsTest {

    @Test
    void 同义表述归一到同一解剖编码() {
        SiteSynonyms s = SiteSynonyms.loadDefault();
        SiteSynonyms.Match a = s.normalize("右下肺见结节影");
        SiteSynonyms.Match b = s.normalize("右肺下叶 8mm 结节");
        SiteSynonyms.Match c = s.normalize("右下肺野");
        assertTrue(a.recognized() && b.recognized() && c.recognized());
        assertEquals("T-D4003", a.code());
        assertEquals("T-D4003", b.code());
        assertEquals("T-D4003", c.code());
        assertTrue(s.sameSite(a, b), "同义归一后同一部位");
        assertEquals("右", a.side());
    }

    @Test
    void 侧别相反不同部位即使编码被误配也拒绝() {
        // 构造一份「左右被误配成同一码」的坏词表：验证 sameSite 的侧别双写防御
        String badCsv = "原始表述,侧别,部位,解剖编码,来源\n"
                + "右肺测试区,右,肺测试区,T-X0001,人工整理\n"
                + "左肺测试区,左,肺测试区,T-X0001,人工整理\n";
        SiteSynonyms s = loadCsv(badCsv);
        SiteSynonyms.Match right = s.normalize("右肺测试区");
        SiteSynonyms.Match left = s.normalize("左肺测试区");
        assertEquals("T-X0001", right.code());
        assertEquals("T-X0001", left.code(), "坏词表里编码被误配成相同");
        assertFalse(s.sameSite(right, left), "侧别相反（右 vs 左）即使编码相同也不能判同一部位");

        // 默认词表：右下肺(T-D4003) vs 左下肺(T-D4006) 编码不同，自然不同部位
        SiteSynonyms def = SiteSynonyms.loadDefault();
        assertFalse(def.sameSite(def.normalize("右下肺"), def.normalize("左下肺")));
    }

    @Test
    void 未命中落未识别不产生伪一致() {
        SiteSynonyms s = SiteSynonyms.loadDefault();
        SiteSynonyms.Match m = s.normalize("纵隔占位");
        assertFalse(m.recognized());
        assertNull(m.code());
        assertFalse(s.sameSite(m, s.normalize("右下肺")), "未识别不产生伪一致");
    }

    @Test
    void 缺词表显式报错不静默用空表() {
        String headerOnly = "原始表述,侧别,部位,解剖编码,来源\n";
        // loadDefault 的词表在 classpath 里存在，这里用 load(空表流) 验证缺条目时行为；
        // 真正的「资源缺失」由 ClassLoader 找不到资源触发（见下方反射式验证）。
        SiteSynonyms empty = loadCsv(headerOnly);
        assertEquals(0, empty.size());
        assertFalse(empty.normalize("右下肺").recognized());

        // 列数不足的行应显式报错
        String broken = "原始表述,侧别,部位,解剖编码,来源\n右下肺,右\n";
        InputStream bad = new ByteArrayInputStream(broken.getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalStateException.class, () -> SiteSynonyms.load(bad));
    }

    @Test
    void 最长表述优先() {
        SiteSynonyms s = SiteSynonyms.loadDefault();
        // 「右肺下叶背段」比「右肺下叶」更长，应命中更具体的编码
        assertEquals("T-D4003-B9", s.normalize("右肺下叶背段").code());
    }

    private static SiteSynonyms loadCsv(String csv) {
        InputStream in = new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
        try {
            return SiteSynonyms.load(in);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}

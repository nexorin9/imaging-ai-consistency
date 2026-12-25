package com.imagingai.consistency.compare;

import com.imagingai.consistency.model.DimensionVerdict;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 单位归一与容差六类断言：cm→mm / 像素换算 / 绝对命中 / 相对命中 / 两口径取严 / 未配置拒判。 */
class SizeComparatorTest {

    @Test
    void cm换算到mm() {
        assertEquals(10.0, SizeNormalizer.toMillimeters(1.0, "cm"));
        assertEquals(80.0, SizeNormalizer.toMillimeters(8.0, "厘米"));
        assertEquals(5.0, SizeNormalizer.toMillimeters(5.0, "mm"));
    }

    @Test
    void 像素按间距换算缺间距归不了() {
        assertEquals(20.0, SizeNormalizer.toMillimeters(100.0, "px", 0.2));
        assertNull(SizeNormalizer.toMillimeters(100.0, "像素", null), "缺像素间距不猜经验值");
        assertTrue(SizeNormalizer.isNormalizable("px", 0.2));
        assertTrue(!SizeNormalizer.isNormalizable("px", null));
    }

    @Test
    void 绝对口径命中() {
        SizeComparator c = new SizeComparator();
        SizeComparator.Result r = c.compare(8.0, "mm", 8.2, "mm", ToleranceConfig.absolute(1.0));
        assertEquals(DimensionVerdict.CONSISTENT, r.verdict());
        assertEquals("ABS_ONLY", r.usedCriteria());
        assertEquals(1.0, Double.parseDouble(r.thresholdOriginal().replace("abs=", "").split(",")[0]));
        assertEquals(0.2, r.diffMm());

        SizeComparator.Result bad = c.compare(8.0, "mm", 15.0, "mm", ToleranceConfig.absolute(1.0));
        assertEquals(DimensionVerdict.INCONSISTENT, bad.verdict());
    }

    @Test
    void 相对口径命中() {
        SizeComparator c = new SizeComparator();
        // 8 vs 8.4，相对差 0.4/8.4≈4.8%，ratio=0.05 命中；diff=0.4 超过绝对 0.1
        SizeComparator.Result r = c.compare(8.0, "mm", 8.4, "mm", ToleranceConfig.relative(0.05, null));
        assertEquals(DimensionVerdict.CONSISTENT, r.verdict());
        assertEquals("REL_ONLY", r.usedCriteria());
        assertTrue(r.thresholdOriginal().contains("rel=0.05"));
    }

    @Test
    void 两口径都配取较严者() {
        SizeComparator c = new SizeComparator();
        // abs=1.0 允许 diff=0.4；rel=0.02 基线 8.4 允许 0.168 → diff 0.4 超相对 → 取严判不一致
        SizeComparator.Result r = c.compare(8.0, "mm", 8.4, "mm", ToleranceConfig.both(1.0, 0.02, null));
        assertEquals(DimensionVerdict.INCONSISTENT, r.verdict(), "两口径取较严：相对口径不满足");
        assertEquals("ABS_AND_REL_STRICTER", r.usedCriteria());
        // 都满足时判一致
        SizeComparator.Result ok = c.compare(8.0, "mm", 8.05, "mm", ToleranceConfig.both(1.0, 0.02, null));
        assertEquals(DimensionVerdict.CONSISTENT, ok.verdict());
    }

    @Test
    void 未配置拒判不出一致或不一致() {
        SizeComparator c = new SizeComparator();
        SizeComparator.Result r = c.compare(8.0, "mm", 9.0, "mm", ToleranceConfig.unconfigured());
        assertEquals(DimensionVerdict.NEEDS_REVIEW, r.verdict());
        assertEquals(SizeComparator.TOLERANCE_NOT_CONFIGURED, r.reasonCode());
        assertTrue(!r.thresholdOriginal().isEmpty(), "阈值口径原值写进结果供复算");

        // 单位无法归一（像素缺间距）→ 不可比，区别于未配置的拒判
        SizeComparator.Result nc = c.compare(100.0, "px", 120.0, "px", ToleranceConfig.absolute(1.0));
        assertEquals(DimensionVerdict.NOT_COMPARABLE, nc.verdict());
        assertEquals(SizeComparator.UNIT_NOT_NORMALIZABLE, nc.reasonCode());
    }
}

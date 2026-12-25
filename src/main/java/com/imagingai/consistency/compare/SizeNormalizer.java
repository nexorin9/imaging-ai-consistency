package com.imagingai.consistency.compare;

import java.util.Locale;
import java.util.Set;

/**
 * 单位归一：把 mm / cm / 像素统一折算成 mm，尺寸比较才有共同基准。
 *
 * <p>无法归一的单位返回 {@code null}（进「不可判定」，不以 0 代替、不猜）。
 * 像素换算须显式给设备像素间距（mm/px），缺间距时像素单位归不了 —— 不静默用经验值。</p>
 */
public final class SizeNormalizer {

    /** 可归一的单位集合（像素除外，像素需额外参数）。 */
    public static final Set<String> FIXED_UNITS = Set.of("mm", "毫米", "cm", "厘米");

    private SizeNormalizer() {
    }

    /** 折算到毫米（不含像素）；像素或未知单位返回 null。 */
    public static Double toMillimeters(Double value, String unit) {
        return toMillimeters(value, unit, null);
    }

    /**
     * 折算到毫米（含像素）。
     *
     * @param mmPerPixel 设备像素间距（mm/px）；仅在单位为像素时需要，缺失则像素单位归不了
     * @return 折算后的毫米值；单位缺失 / 无法归一 / 像素缺间距时返回 {@code null}
     */
    public static Double toMillimeters(Double value, String unit, Double mmPerPixel) {
        if (value == null) {
            return null;
        }
        String u = unit == null ? "" : unit.trim().toLowerCase(Locale.ROOT);
        return switch (u) {
            case "mm", "毫米" -> value;
            case "cm", "厘米" -> value * 10.0;
            case "px", "pixel", "pixels", "像素" -> {
                if (mmPerPixel == null || mmPerPixel <= 0) {
                    yield null; // 缺像素间距 → 不可归一，不猜经验值
                }
                yield value * mmPerPixel;
            }
            default -> null;
        };
    }

    /** 单位是否可归一（用于区分「缺尺寸」与「单位不可判定」）。 */
    public static boolean isNormalizable(String unit, Double mmPerPixel) {
        if (unit == null) {
            return false;
        }
        String u = unit.trim().toLowerCase(Locale.ROOT);
        if (FIXED_UNITS.contains(u)) {
            return true;
        }
        return (u.equals("px") || u.equals("pixel") || u.equals("pixels") || u.equals("像素"))
                && mmPerPixel != null && mmPerPixel > 0;
    }
}

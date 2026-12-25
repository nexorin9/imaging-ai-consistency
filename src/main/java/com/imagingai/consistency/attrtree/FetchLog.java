package com.imagingai.consistency.attrtree;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 取数记录：每批取回后按原因码分组的「未取数」计数，进批跑摘要。
 *
 * <p>纪律：缺字段一律显式登记原因码，不用默认值糊过去 —— 默认值只用于让当前这条取值不崩，
 * 「这个字段其实没取到」必须留痕，进批跑摘要让评审看到本批缺了哪些字段。</p>
 */
public final class FetchLog {

    /** 一次未取数事件。 */
    public record Miss(String path, String reasonCode, String detail) {
    }

    /** 原因码。 */
    public static final String PATH_MISSING = "FETCH_PATH_MISSING";      // 路径不存在 / 缺 tag
    public static final String INDEX_OUT_OF_RANGE = "FETCH_INDEX_OOR";   // 多值序号越界
    public static final String TYPE_MISMATCH = "FETCH_TYPE_MISMATCH";    // 类型不符（数值路径拿到字符串等）
    public static final String ITEM_OUT_OF_RANGE = "FETCH_ITEM_OOR";    // item 序号越界

    private final java.util.List<Miss> misses = new java.util.ArrayList<>();

    /** 登记一次未取数。 */
    public void miss(String path, String reasonCode, String detail) {
        misses.add(new Miss(path, reasonCode, detail == null ? "" : detail));
    }

    /** 未取数总次数。 */
    public int size() {
        return misses.size();
    }

    /** 按原因码分组计数（LinkedHashMap 保持首次出现顺序，便于批跑摘要稳定）。 */
    public Map<String, Integer> countByReason() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Miss m : misses) {
            out.merge(m.reasonCode(), 1, Integer::sum);
        }
        return out;
    }

    /** 明细（只读）。 */
    public List<Miss> misses() {
        return java.util.Collections.unmodifiableList(misses);
    }

    /** 批跑摘要行（可直接进日志）：按原因码分组的缺字段计数。 */
    public String summary() {
        Map<String, Integer> byReason = countByReason();
        if (byReason.isEmpty()) {
            return "FETCH_SUMMARY misses=0";
        }
        StringBuilder sb = new StringBuilder("FETCH_SUMMARY misses=").append(misses.size()).append(" ");
        byReason.forEach((code, n) -> sb.append(code).append('=').append(n).append(' '));
        return sb.toString().trim();
    }

    /** 清空（下一批复用）。 */
    public void clear() {
        misses.clear();
    }
}

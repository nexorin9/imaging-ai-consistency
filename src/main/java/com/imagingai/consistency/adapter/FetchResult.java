package com.imagingai.consistency.adapter;

import java.util.List;

/**
 * 取数结果容器：正常记录与两类异常登记分开。
 * missing = 未取到的条目；dirty = 取到但不可用的脏行，二者都不许静默丢弃。
 */
public record FetchResult<T>(
        List<T> records,
        List<String> missing,
        List<String> dirty,
        String sourceLabel,
        String nextCursor) {

    public FetchResult(List<T> records, List<String> missing, List<String> dirty, String sourceLabel) {
        this(records, missing, dirty, sourceLabel, null);
    }

    public FetchResult {
        records = List.copyOf(records);
        missing = List.copyOf(missing);
        dirty = List.copyOf(dirty);
    }
}

package com.imagingai.consistency.adapter;

import java.nio.file.Path;
import java.util.Map;

/** 一次取数的输入：批次号 + 来源路径 + 适配选项（不在这里放凭据）。 */
public record FetchQuery(String batchId, Path source, Map<String, String> options) {

    public FetchQuery {
        options = options == null ? Map.of() : Map.copyOf(options);
    }
}

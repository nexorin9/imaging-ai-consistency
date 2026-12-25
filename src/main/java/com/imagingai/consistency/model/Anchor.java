package com.imagingai.consistency.model;

/**
 * 取值锚点 —— 每一个被取出来的字段值都要能点回它的来源。
 *
 * <p>源产品主路径的对应语义是「按属性路径取值」：值不是孤零零字符串，
 * 而是连同「它是从哪棵树的哪条路径上取出来的」一起交出去。本产品把这件事
 * 落到报告正文与厂商标注清单上：锚点 = 来源文件 + 行号 + 字符区间。</p>
 */
public record Anchor(String source, int line, int charStart, int charEnd) {

    /** 简写引用，形如 {@code report-findings.txt:3}。 */
    public String ref() {
        return source + ":" + line;
    }

    @Override
    public String toString() {
        return ref() + "[" + charStart + "," + charEnd + ")";
    }
}

package com.imagingai.consistency.metrics;

/** 复算差异：定位到行号与列名。 */
public record RecheckDifference(int line, String column, String expected, String actual, String detail) {

    public String location() {
        return "line " + line + " column " + column;
    }
}

package com.aoizz.jncrypt.desensitize;

import com.aoizz.jncrypt.enums.DesensitizeRule;

/**
 * 一次脱敏调用的上下文：规则、参数、字段来源。
 *
 * <p>不可变对象，由引擎在编译期构建并复用。</p>
 */
public final class DesensitizeMeta {

    private final DesensitizeRule rule;
    private final int prefixKeep;
    private final int suffixKeep;
    private final char maskChar;
    private final String fieldName;
    private final String declaringClass;

    public DesensitizeMeta(DesensitizeRule rule, int prefixKeep, int suffixKeep,
                           char maskChar, String fieldName, String declaringClass) {
        this.rule = rule;
        this.prefixKeep = prefixKeep;
        this.suffixKeep = suffixKeep;
        this.maskChar = maskChar;
        this.fieldName = fieldName;
        this.declaringClass = declaringClass;
    }

    public DesensitizeRule rule() {
        return rule;
    }

    /** 保留前 n 位；已解析为具体值，不会是 -1。 */
    public int prefixKeep() {
        return prefixKeep;
    }

    /** 保留后 n 位；已解析为具体值，不会是 -1。 */
    public int suffixKeep() {
        return suffixKeep;
    }

    public char maskChar() {
        return maskChar;
    }

    public String fieldName() {
        return fieldName;
    }

    public String declaringClass() {
        return declaringClass;
    }

    @Override
    public String toString() {
        return "DesensitizeMeta{rule=" + rule + ", prefix=" + prefixKeep
                + ", suffix=" + suffixKeep + ", field=" + declaringClass + "#" + fieldName + "}";
    }
}

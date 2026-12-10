package com.aoizz.jncrypt.desensitize.rules;

/**
 * 脱敏基础工具。
 *
 * <p>所有方法都是纯函数，线程安全，不校验 null（由引擎保证非 null）。</p>
 */
final class Masks {

    private Masks() {
    }

    /**
     * 保留首尾、遮蔽中间。
     *
     * <p>当 {@code prefix + suffix >= length} 时整体遮蔽——宁可多遮，不可泄漏。
     * 这是因为按规则打算保留的部分如果已经覆盖了全文，说明数据本身不符合预期格式，
     * 此时保留任何原文都可能暴露完整值。</p>
     */
    static String middle(String s, int prefix, int suffix, char mask) {
        int len = s.length();
        if (len == 0) {
            return s;
        }
        if (prefix < 0) {
            prefix = 0;
        }
        if (suffix < 0) {
            suffix = 0;
        }
        if (prefix + suffix >= len) {
            return repeat(mask, len);
        }
        StringBuilder sb = new StringBuilder(len);
        sb.append(s, 0, prefix);
        for (int i = prefix; i < len - suffix; i++) {
            sb.append(mask);
        }
        if (suffix > 0) {
            sb.append(s, len - suffix, len);
        }
        return sb.toString();
    }

    /** 整体遮蔽，长度与原值一致。 */
    static String all(String s, char mask) {
        return repeat(mask, s.length());
    }

    /** 整体遮蔽为固定长度。 */
    static String all(int length, char mask) {
        return repeat(mask, length);
    }

    static String repeat(char c, int n) {
        if (n <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * 按分组补齐分隔符的遮蔽，用于银行卡这类需要可读性的场景。
     *
     * <p>例：{@code 6222021234567890123} → {@code 6222 **** **** 0123}（group=4）</p>
     */
    static String grouped(String s, int prefix, int suffix, char mask, int group, char separator) {
        int len = s.length();
        if (len == 0) {
            return s;
        }
        if (prefix + suffix >= len) {
            return all(s, mask);
        }
        StringBuilder sb = new StringBuilder(len + len / group);
        for (int i = 0; i < len; i++) {
            if (i > 0 && i % group == 0) {
                sb.append(separator);
            }
            boolean keep = i < prefix || i >= len - suffix;
            sb.append(keep ? s.charAt(i) : mask);
        }
        return sb.toString();
    }
}

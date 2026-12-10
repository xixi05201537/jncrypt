package com.aoizz.jncrypt.sample.extension.desensitize;

import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.spi.DesensitizeHandler;

/**
 * 【示例 2c】自定义脱敏 —— 登录名脱敏。
 *
 * <p>规则：</p>
 * <ul>
 *   <li>长度 ≤ 2：全部遮蔽</li>
 *   <li>长度 3–5：保留首尾各 1 位</li>
 *   <li>长度 ≥ 6：保留前 2 后 1</li>
 * </ul>
 *
 * <pre>
 * ab          → **
 * abc         → a*c
 * abcdef      → ab***f
 * </pre>
 *
 * <p>演示了「同一规则内部按长度分档」的写法——比固定保留位数更贴合实际体验：
 * 短用户名保留太多等于没遮，长用户名保留太少又难以辨识。</p>
 */
public class UsernameMaskHandler implements DesensitizeHandler {

    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        int len = plain.length();
        char mask = meta.maskChar();

        if (len <= 2) {
            return repeat(mask, len);
        }
        if (len <= 5) {
            // 保留首尾各 1 位
            return plain.charAt(0) + repeat(mask, len - 2) + plain.charAt(len - 1);
        }
        // 保留前 2 后 1
        return plain.substring(0, 2) + repeat(mask, len - 3) + plain.charAt(len - 1);
    }

    private static String repeat(char c, int n) {
        if (n <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}

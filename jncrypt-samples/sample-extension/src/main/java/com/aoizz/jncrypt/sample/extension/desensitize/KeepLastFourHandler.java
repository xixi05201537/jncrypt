package com.aoizz.jncrypt.sample.extension.desensitize;

import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.spi.DesensitizeHandler;

/**
 * 【示例 2b】自定义脱敏 —— 只保留最后 4 位。
 *
 * <p>适合证件号、卡号这类「只需要看后四位辨识」的场景：</p>
 *
 * <pre>{@code
 * @Desensitize(handler = KeepLastFourHandler.class)
 * private String certNo;       // 110101199001011234 → **************1234
 * }</pre>
 *
 * <p>与内置 {@code ID_CARD} 的区别：内置规则保留前 3 后 4，
 * 而这个处理器<b>不保留任何前缀</b>，安全性更高。</p>
 */
public class KeepLastFourHandler implements DesensitizeHandler {

    private static final int KEEP = 4;

    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        char mask = meta.maskChar();

        if (plain.length() <= KEEP) {
            // 原值不超过 4 位，全部遮蔽
            StringBuilder sb = new StringBuilder(plain.length());
            for (int i = 0; i < plain.length(); i++) {
                sb.append(mask);
            }
            return sb.toString();
        }

        int stars = plain.length() - KEEP;
        StringBuilder sb = new StringBuilder(plain.length());
        for (int i = 0; i < stars; i++) {
            sb.append(mask);
        }
        sb.append(plain, plain.length() - KEEP, plain.length());
        return sb.toString();
    }
}

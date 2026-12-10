package com.aoizz.jncrypt.sample.extension.desensitize;

import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.spi.DesensitizeHandler;

/**
 * 【示例 2】自定义脱敏处理器 —— 按注解参数保留首尾。
 *
 * <p>实现 {@link DesensitizeHandler}，在注解上指定：</p>
 *
 * <pre>{@code
 * @Desensitize(handler = CustomMaskHandler.class, prefixKeep = 2, suffixKeep = 2)
 * private String secret;       // abcdefgh → ab****gh
 * }</pre>
 *
 * <h3>注意事项</h3>
 * <ul>
 *   <li><b>必须有无参构造方法</b> —— 组件会反射实例化并缓存单例；</li>
 *   <li><b>必须无状态、线程安全</b> —— 同一实例被并发调用；</li>
 *   <li><b>不能返回 null</b> —— 返回 null 会被当作空串；</li>
 *   <li><b>抛异常不会中断业务</b> —— 组件会捕获并保留原值、记录 WARN。</li>
 * </ul>
 */
public class CustomMaskHandler implements DesensitizeHandler {

    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        int head = meta.prefixKeep();
        int tail = meta.suffixKeep();
        char mask = meta.maskChar();

        // 遵循「宁可多遮」原则：保留位数覆盖全文时整体遮蔽
        if (plain.length() <= head + tail) {
            return repeat(mask, plain.length());
        }

        StringBuilder sb = new StringBuilder(plain.length());
        sb.append(plain, 0, head);
        for (int i = head; i < plain.length() - tail; i++) {
            sb.append(mask);
        }
        if (tail > 0) {
            sb.append(plain, plain.length() - tail, plain.length());
        }
        return sb.toString();
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}

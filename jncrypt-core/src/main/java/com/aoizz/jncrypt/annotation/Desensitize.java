package com.aoizz.jncrypt.annotation;

import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.spi.DesensitizeHandler;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 脱敏注解。只影响读取路径：数据库仍是明文，业务层看到的是脱敏后的值。
 *
 * <pre>{@code
 * // 用内置规则
 * @Desensitize(rule = DesensitizeRule.MOBILE)
 * private String mobile;          // 13812345678 → 138****5678
 *
 * // 自定义保留首尾位数（即自定义起始/结束位置）
 * @Desensitize(rule = DesensitizeRule.RETAIN, prefixKeep = 2, suffixKeep = 2)
 * private String secret;          // abcdefgh → ab****gh
 *
 * // 自定义处理器
 * @Desensitize(handler = MyMasker.class)
 * private String custom;
 * }</pre>
 *
 * <p>可与 {@link Encrypt} 叠加，此时读取顺序为：<b>先解密、后脱敏</b>。</p>
 */
@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Desensitize {

    /** 内置规则。配合 {@link #handler()} 时可写 {@link DesensitizeRule#CUSTOM}。 */
    DesensitizeRule rule() default DesensitizeRule.CUSTOM;

    /** 自定义处理器。指定后优先于 {@link #rule()}。 */
    Class<? extends DesensitizeHandler> handler() default DesensitizeHandler.class;

    /**
     * 保留前 n 位（起始位置保留位数）；-1 表示使用规则自身的默认值。
     *
     * <p>对 {@link DesensitizeRule#RETAIN} 必填（未填时默认 3），
     * 也可用于覆盖其它规则的默认保留位数。</p>
     */
    int prefixKeep() default -1;

    /** 保留后 n 位（结束位置保留位数）；-1 表示使用规则自身的默认值。 */
    int suffixKeep() default -1;

    /** 遮蔽字符。 */
    char maskChar() default '*';
}

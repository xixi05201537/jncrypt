package com.aoizz.jncrypt.annotation;

import com.aoizz.jncrypt.enums.QueryMode;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 字段加密注解。
 *
 * <p>写入时：拦截 {@code Executor.update}，把字段值加密后写入数据库，随后恢复入参对象上
 * 的明文（引用不变，主键回填不受影响）。</p>
 *
 * <p>读取时：拦截 {@code Executor.query}，把密文原地解密为明文。</p>
 *
 * <pre>{@code
 * @Encrypt                                    // 默认算法 + 随机 IV
 * private String idCard;
 *
 * @Encrypt(query = QueryMode.EQUAL)           // 确定性加密，支持 where 等值查询
 * private String mobile;
 * }</pre>
 */
@Target({ElementType.FIELD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Encrypt {

    /** 算法名，留空表示使用全局配置的默认算法。 */
    String algorithm() default "";

    /**
     * 查询模式。
     *
     * <p>{@link QueryMode#EQUAL} 使用确定性加密：同明文恒得同密文，从而支持
     * {@code where col = #{value}} 与唯一索引，但会泄露相等性与频率分布，请谨慎评估。</p>
     */
    QueryMode query() default QueryMode.NONE;
}

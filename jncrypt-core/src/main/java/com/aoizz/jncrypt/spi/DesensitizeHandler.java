package com.aoizz.jncrypt.spi;

import com.aoizz.jncrypt.desensitize.DesensitizeMeta;

/**
 * 脱敏处理器 SPI。
 *
 * <p>实现类必须无状态、线程安全。可通过
 * {@code @Desensitize(handler = MyHandler.class)} 或配置注册使用。</p>
 */
public interface DesensitizeHandler {

    /**
     * @param plain 原始明文，保证非 null
     * @param meta  注解上的参数与字段上下文
     * @return 脱敏后的值，不得返回 null（返回 null 会被引擎按空串处理）
     */
    String mask(String plain, DesensitizeMeta meta);

    /** 处理器名称，用于配置引用。默认取类名。 */
    default String name() {
        return getClass().getName();
    }
}

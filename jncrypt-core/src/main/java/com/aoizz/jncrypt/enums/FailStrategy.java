package com.aoizz.jncrypt.enums;

/** 加解密失败时的行为。 */
public enum FailStrategy {

    /**
     * 返回原值并记录 ERROR 日志与失败计数。
     *
     * <p>默认值，保证密钥配置异常时不炸业务。但这意味着密钥配错时，
     * 系统会在无人察觉的情况下明文读写——务必接入 {@code jncrypt.crypto.failures} 指标。</p>
     */
    RETURN_ORIGINAL,

    /** 抛出异常，让问题立刻暴露。适合对合规要求严格的场景。 */
    THROW,

    /** 返回 null。 */
    NULL
}

package com.aoizz.jncrypt.spi;

import com.aoizz.jncrypt.crypto.KeyEntry;

/**
 * 密钥提供者 SPI。
 *
 * <p>生产环境应实现本接口接入 KMS / Vault / HSM，避免密钥出现在配置文件或代码仓库中。</p>
 */
public interface KeyProvider {

    /** 当前用于加密的主密钥。 */
    KeyEntry primary();

    /**
     * 按版本取密钥，用于解密历史密文与密钥轮换。
     *
     * @return 找不到时返回 null（引擎将按失败策略处理）
     */
    KeyEntry byVersion(String version);

    default java.util.Collection<KeyEntry> queryKeys() {
        return java.util.Collections.singletonList(primary());
    }

    /** 是否支持多版本共存。 */
    default boolean supportsRotation() {
        return false;
    }
}

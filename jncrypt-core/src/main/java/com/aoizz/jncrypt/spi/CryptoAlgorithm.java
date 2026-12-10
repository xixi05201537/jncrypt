package com.aoizz.jncrypt.spi;

import com.aoizz.jncrypt.crypto.KeyEntry;

/**
 * 对称加密算法 SPI。
 *
 * <p>实现必须线程安全。引擎不保存状态，每次调用都传入 {@link KeyEntry}。</p>
 */
public interface CryptoAlgorithm {

    /** 算法名，对应密文前缀中的算法段，例如 {@code SM4CBC}。 */
    String name();

    /**
     * 加密。
     *
     * @param plain 明文字节
     * @param key   密钥
     * @param iv    初始向量，长度必须等于 {@link #ivLength()}；
     *              确定性算法由引擎按明文派生后传入
     */
    byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv);

    /**
     * 解密。
     *
     * @param cipher 密文字节（不含 IV）
     * @param key    密钥
     * @param iv     初始向量
     */
    byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv);

    /** IV 长度（字节）。0 表示算法不使用 IV。 */
    int ivLength();

    /**
     * 密钥长度（字节）。
     *
     * <p>引擎会把任意长度的密钥归一化到这个长度，因此使用方不必精确配置
     * 16/24/32 字节的密钥。</p>
     */
    default int keyLength() {
        return 16;
    }

    /** 是否为确定性算法。确定性算法的 IV 由明文派生，同一明文恒得同一密文。 */
    boolean deterministic();
}

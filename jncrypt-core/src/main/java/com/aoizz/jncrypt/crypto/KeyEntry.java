package com.aoizz.jncrypt.crypto;

/**
 * 一条密钥：版本号 + 原始字节。
 *
 * <p>{@link #toString()} 有意隐藏密钥内容，避免被误打进日志。</p>
 */
public final class KeyEntry {

    private final String version;
    private final byte[] key;

    public KeyEntry(String version, byte[] key) {
        if (key == null || key.length == 0) {
            throw new IllegalArgumentException("密钥不能为空");
        }
        this.version = version == null ? "v1" : version;
        this.key = key.clone();
    }

    public String version() {
        return version;
    }

    /** 返回密钥副本，调用方修改不会影响本对象。 */
    public byte[] key() {
        return key.clone();
    }

    /** 直接返回内部数组，仅供加密引擎内部使用以避免每次拷贝。 */
    public byte[] keyUnsafe() {
        return key;
    }

    public int length() {
        return key.length;
    }

    @Override
    public String toString() {
        return "KeyEntry{version='" + version + "', length=" + key.length + ", key=***}";
    }
}

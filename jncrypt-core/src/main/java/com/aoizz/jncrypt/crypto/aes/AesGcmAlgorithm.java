package com.aoizz.jncrypt.crypto.aes;

import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;

/**
 * AES-256-GCM（JDK 内置，零依赖）。
 *
 * <p>相比 SM4-CBC 多一层完整性校验：密文被篡改会在解密时抛
 * {@code AEADBadTagException}，而不是解出乱码。</p>
 *
 * <p>非确定性（随机 IV），不支持等值查询。</p>
 */
public class AesGcmAlgorithm implements CryptoAlgorithm {

    public static final String NAME = "AESGCM";

    private static final int TAG_BITS = 128;
    private static final int NONCE_LEN = 12;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(key.keyUnsafe(), "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            return cipher.doFinal(plain);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM 加密失败", e);
        }
    }

    @Override
    public byte[] decrypt(byte[] cipherBytes, KeyEntry key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key.keyUnsafe(), "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));
            return cipher.doFinal(cipherBytes);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM 解密失败（密文可能被篡改或密钥不匹配）", e);
        }
    }

    @Override
    public int ivLength() {
        return NONCE_LEN;
    }

    @Override
    public int keyLength() {
        return 32;
    }

    @Override
    public boolean deterministic() {
        return false;
    }
}

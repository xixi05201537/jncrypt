package com.aoizz.jncrypt.sample.extension.crypto;

import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;

/**
 * 【示例 1b】自定义加密算法 —— 一个真实可用的 AES-128-CBC 实现。
 *
 * <p>相比 {@link XorAlgorithm}，这个示例展示了接入真实算法需要处理的三件事：</p>
 * <ol>
 *   <li><b>IV 长度</b>：AES 块大小 16 字节，必须声明 {@code ivLength() == 16}；</li>
 *   <li><b>异常包装</b>：JDK 的 {@code GeneralSecurityException} 要转成运行时异常，
 *       引擎会捕获并按 {@code fail-strategy} 处理；</li>
 *   <li><b>密钥长度</b>：AES-128 需要 16 字节，引擎负责把用户配置的任意密钥归一化。</li>
 * </ol>
 *
 * <p>用法：{@code @Encrypt(algorithm = "AESCBC")}</p>
 */
@Component
public class AesCbcAlgorithm implements CryptoAlgorithm {

    public static final String NAME = "AESCBC";

    private static final String TRANSFORMATION = "AES/CBC/PKCS5Padding";
    private static final int BLOCK = 16;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(key.keyUnsafe(), "AES"),
                    new IvParameterSpec(iv));
            return cipher.doFinal(plain);
        } catch (GeneralSecurityException e) {
            // 包成运行时异常，引擎会按 fail-strategy（默认 RETURN_ORIGINAL）处理
            throw new IllegalStateException("AES-CBC 加密失败", e);
        }
    }

    @Override
    public byte[] decrypt(byte[] cipherBytes, KeyEntry key, byte[] iv) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(key.keyUnsafe(), "AES"),
                    new IvParameterSpec(iv));
            return cipher.doFinal(cipherBytes);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-CBC 解密失败（密文损坏或密钥不匹配）", e);
        }
    }

    @Override
    public int ivLength() {
        return BLOCK;
    }

    @Override
    public int keyLength() {
        return 16;          // AES-128
    }

    @Override
    public boolean deterministic() {
        return false;       // 随机 IV，不支持等值查询
    }
}

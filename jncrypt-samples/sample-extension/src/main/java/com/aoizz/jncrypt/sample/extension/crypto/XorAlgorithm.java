package com.aoizz.jncrypt.sample.extension.crypto;

import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import org.springframework.stereotype.Component;

/**
 * 【示例 1】自定义加密算法。
 *
 * <p>实现 {@link CryptoAlgorithm} 并声明为 Spring Bean，即可通过
 * {@code @Encrypt(algorithm = "XOR")} 使用。</p>
 *
 * <p><b>这是一个教学用的算法，不具备实际安全性</b>——只是为了让扩展流程
 * 可以跑通、可以被测试。生产环境应替换为 HSM、国密卡、或其它真正的对称算法。</p>
 *
 * <h3>实现要点</h3>
 * <table border="1">
 *   <tr><th>方法</th><th>要求</th></tr>
 *   <tr><td>{@link #name()}</td>
 *       <td>唯一标识，会写入密文前缀 {@code ENC$1$<i>XOR</i>$v1$...}。
 *           与内置同名（如 "SM4CBC"）会覆盖内置实现</td></tr>
 *   <tr><td>{@link #ivLength()}</td>
 *       <td>IV 字节数。返回 0 表示算法不使用 IV（如本示例的流式异或）</td></tr>
 *   <tr><td>{@link #keyLength()}</td>
 *       <td>密钥字节数。引擎会把任意长度密钥归一化到此长度</td></tr>
 *   <tr><td>{@link #deterministic()}</td>
 *       <td>true 表示同一明文恒得同一密文，可用于等值查询</td></tr>
 * </table>
 *
 * <h3>线程安全</h3>
 * <p>同一个实例会被并发调用，<b>绝不能持有可变状态</b>。
 * 密钥每次都由引擎通过参数传入，不要在字段里缓存明文或中间结果。</p>
 */
@Component
public class XorAlgorithm implements CryptoAlgorithm {

    /** 算法名。会出现在密文前缀中，解密时按此路由。 */
    public static final String NAME = "XOR";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        // 引擎已保证 key 长度等于 keyLength()
        byte[] k = key.keyUnsafe();
        byte[] out = new byte[plain.length];
        for (int i = 0; i < plain.length; i++) {
            out[i] = (byte) (plain[i] ^ k[i % k.length]);
        }
        return out;
    }

    @Override
    public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
        // 异或是对称的：加密与解密是同一个操作
        return encrypt(cipher, key, iv);
    }

    @Override
    public int ivLength() {
        // 不使用 IV
        return 0;
    }

    @Override
    public int keyLength() {
        return 16;
    }

    @Override
    public boolean deterministic() {
        // 同密钥 + 同明文 → 同密文，因此可用于等值查询
        return true;
    }
}

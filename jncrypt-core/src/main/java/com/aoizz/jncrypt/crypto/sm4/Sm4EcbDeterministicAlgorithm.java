package com.aoizz.jncrypt.crypto.sm4;

import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;

/**
 * SM4-ECB，确定性加密。
 *
 * <p>同一明文恒得同一密文，因此支持 {@code where col = #{param}} 等值查询与唯一索引。
 * 代价是泄露相等性与频率分布——相同手机号在库里是相同密文。</p>
 *
 * <p>本算法只是把 ECB 作为确定性原语，实际 IV 仍由引擎按
 * {@code HMAC-SM3(key, plaintext)} 派生后参与 CBC，避免 ECB 的块重排弱点。
 * 若直接使用本类的 {@link #deterministic()} 标志，引擎会为同一明文派生固定 IV，
 * 从而得到稳定的密文。</p>
 */
public class Sm4EcbDeterministicAlgorithm implements CryptoAlgorithm {

    public static final String NAME = "SM4DET";

    private final Sm4CbcAlgorithm delegate = new Sm4CbcAlgorithm();

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        // 用引擎派生的确定性 IV 走 CBC，得到稳定密文
        return delegate.encrypt(plain, key, iv);
    }

    @Override
    public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
        return delegate.decrypt(cipher, key, iv);
    }

    @Override
    public int ivLength() {
        return Sm4.BLOCK_SIZE;
    }

    @Override
    public int keyLength() {
        return Sm4.KEY_SIZE;
    }

    @Override
    public boolean deterministic() {
        return true;
    }
}

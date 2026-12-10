package com.aoizz.jncrypt.crypto.sm4;

import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;

/**
 * SM4-CBC 工作模式，PKCS#7 填充。
 *
 * <p>CBC 要求逐块串联，因此每次加解密都会重新扩展密钥。单字段加密耗时在微秒级，
 * 对整体查询性能影响可忽略；若成为瓶颈，可在上层为 {@link KeyEntry} 缓存轮密钥。</p>
 *
 * <p>本实现不带完整性校验。如需防篡改，可切换到 GCM 模式（需 BouncyCastle）。</p>
 */
public class Sm4CbcAlgorithm implements CryptoAlgorithm {

    public static final String NAME = "SM4CBC";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        checkIv(iv);
        int[] rk = Sm4.expandKey(key.keyUnsafe());

        byte[] padded = pkcs7Pad(plain, Sm4.BLOCK_SIZE);
        byte[] out = new byte[padded.length];
        byte[] prev = iv.clone();

        for (int off = 0; off < padded.length; off += Sm4.BLOCK_SIZE) {
            // CBC：明文块先与上一密文块异或
            byte[] block = new byte[Sm4.BLOCK_SIZE];
            for (int i = 0; i < Sm4.BLOCK_SIZE; i++) {
                block[i] = (byte) (padded[off + i] ^ prev[i]);
            }
            Sm4.encryptBlock(rk, block, 0, out, off);
            System.arraycopy(out, off, prev, 0, Sm4.BLOCK_SIZE);
        }
        return out;
    }

    @Override
    public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
        checkIv(iv);
        if (cipher.length == 0 || cipher.length % Sm4.BLOCK_SIZE != 0) {
            throw new IllegalArgumentException("密文长度必须是 16 的整数倍，实际 " + cipher.length);
        }
        int[] rk = Sm4.expandKey(key.keyUnsafe());

        byte[] out = new byte[cipher.length];
        byte[] prev = iv.clone();
        byte[] decrypted = new byte[Sm4.BLOCK_SIZE];

        for (int off = 0; off < cipher.length; off += Sm4.BLOCK_SIZE) {
            Sm4.decryptBlock(rk, cipher, off, decrypted, 0);
            for (int i = 0; i < Sm4.BLOCK_SIZE; i++) {
                out[off + i] = (byte) (decrypted[i] ^ prev[i]);
            }
            System.arraycopy(cipher, off, prev, 0, Sm4.BLOCK_SIZE);
        }
        return pkcs7Unpad(out);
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
        return false;
    }

    private static void checkIv(byte[] iv) {
        if (iv == null || iv.length != Sm4.BLOCK_SIZE) {
            throw new IllegalArgumentException(
                    "SM4-CBC 的 IV 必须是 16 字节，实际 " + (iv == null ? "null" : iv.length));
        }
    }

    static byte[] pkcs7Pad(byte[] data, int blockSize) {
        int padLen = blockSize - (data.length % blockSize);
        byte[] out = new byte[data.length + padLen];
        System.arraycopy(data, 0, out, 0, data.length);
        for (int i = data.length; i < out.length; i++) {
            out[i] = (byte) padLen;
        }
        return out;
    }

    static byte[] pkcs7Unpad(byte[] data) {
        if (data.length == 0) {
            throw new IllegalArgumentException("密文为空");
        }
        int padLen = data[data.length - 1] & 0xff;
        if (padLen == 0 || padLen > Sm4.BLOCK_SIZE || padLen > data.length) {
            throw new IllegalArgumentException("填充非法，密文可能被损坏");
        }
        // 逐字节校验填充，任何不一致都视为损坏
        for (int i = data.length - padLen; i < data.length; i++) {
            if ((data[i] & 0xff) != padLen) {
                throw new IllegalArgumentException("填充非法，密文可能被损坏");
            }
        }
        byte[] out = new byte[data.length - padLen];
        System.arraycopy(data, 0, out, 0, out.length);
        return out;
    }
}

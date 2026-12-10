package com.aoizz.jncrypt.crypto.sm4;

/**
 * 纯 Java 实现的 SM3 密码杂凑算法（GB/T 32905-2016）。
 *
 * <p>用于确定性加密的 IV 派生与 HMAC 构造。零第三方依赖——
 * JDK 自带 Provider 并不提供 SM3（{@code HmacSM3} 通常只在 BouncyCastle 中可用），
 * 因此这里直接实现，避免为此引入一个 6MB 的依赖。</p>
 *
 * <p>无状态，线程安全。</p>
 */
public final class Sm3 {

    /** 摘要长度：32 字节。 */
    public static final int DIGEST_SIZE = 32;

    private static final int BLOCK_SIZE = 64;

    private static final int IV_A = 0x7380166f;
    private static final int IV_B = 0x4914b2b9;
    private static final int IV_C = 0x172442d7;
    private static final int IV_D = 0xda8a0600;
    private static final int IV_E = 0xa96f30bc;
    private static final int IV_F = 0x163138aa;
    private static final int IV_G = 0xe38dee4d;
    private static final int IV_H = 0xb0fb0e4e;

    private Sm3() {
    }

    /** 计算摘要。 */
    public static byte[] digest(byte[] data) {
        return digest(data, 0, data.length);
    }

    public static byte[] digest(byte[] data, int off, int len) {
        int[] v = {IV_A, IV_B, IV_C, IV_D, IV_E, IV_F, IV_G, IV_H};

        // 填充：0x80 + 若干 0x00 + 64 位长度（比特）
        long bitLen = (long) len * 8;
        int padLen = BLOCK_SIZE - ((len + 9) % BLOCK_SIZE);
        if (padLen == BLOCK_SIZE) {
            padLen = 0;
        }
        int total = len + 1 + padLen + 8;
        byte[] m = new byte[total];
        System.arraycopy(data, off, m, 0, len);
        m[len] = (byte) 0x80;
        for (int i = 0; i < 8; i++) {
            m[total - 1 - i] = (byte) (bitLen >>> (8 * i));
        }

        int[] w = new int[68];
        int[] w1 = new int[64];
        for (int i = 0; i < total; i += BLOCK_SIZE) {
            for (int j = 0; j < 16; j++) {
                w[j] = ((m[i + j * 4] & 0xff) << 24)
                        | ((m[i + j * 4 + 1] & 0xff) << 16)
                        | ((m[i + j * 4 + 2] & 0xff) << 8)
                        | (m[i + j * 4 + 3] & 0xff);
            }
            for (int j = 16; j < 68; j++) {
                int x = w[j - 16] ^ w[j - 9] ^ Integer.rotateLeft(w[j - 3], 15);
                w[j] = p1(x) ^ Integer.rotateLeft(w[j - 13], 7) ^ w[j - 6];
            }
            for (int j = 0; j < 64; j++) {
                w1[j] = w[j] ^ w[j + 4];
            }

            int a = v[0], b = v[1], c = v[2], d = v[3];
            int e = v[4], f = v[5], g = v[6], h = v[7];

            for (int j = 0; j < 64; j++) {
                int t = j < 16 ? 0x79cc4519 : 0x7a879d8a;
                int ss1 = Integer.rotateLeft(
                        Integer.rotateLeft(a, 12) + e + Integer.rotateLeft(t, j % 32), 7);
                int ss2 = ss1 ^ Integer.rotateLeft(a, 12);
                int tt1 = ff(a, b, c, j) + d + ss2 + w1[j];
                int tt2 = gg(e, f, g, j) + h + ss1 + w[j];
                d = c;
                c = Integer.rotateLeft(b, 9);
                b = a;
                a = tt1;
                h = g;
                g = Integer.rotateLeft(f, 19);
                f = e;
                e = p0(tt2);
            }

            v[0] ^= a;
            v[1] ^= b;
            v[2] ^= c;
            v[3] ^= d;
            v[4] ^= e;
            v[5] ^= f;
            v[6] ^= g;
            v[7] ^= h;
        }

        byte[] out = new byte[DIGEST_SIZE];
        for (int i = 0; i < 8; i++) {
            out[i * 4] = (byte) (v[i] >>> 24);
            out[i * 4 + 1] = (byte) (v[i] >>> 16);
            out[i * 4 + 2] = (byte) (v[i] >>> 8);
            out[i * 4 + 3] = (byte) v[i];
        }
        return out;
    }

    /**
     * HMAC-SM3。
     *
     * @param key 任意长度密钥，超长时先摘要
     */
    public static byte[] hmac(byte[] key, byte[] message) {
        byte[] k = key.length > BLOCK_SIZE ? digest(key) : key;
        byte[] block = new byte[BLOCK_SIZE];
        System.arraycopy(k, 0, block, 0, k.length);

        byte[] ipad = new byte[BLOCK_SIZE];
        byte[] opad = new byte[BLOCK_SIZE];
        for (int i = 0; i < BLOCK_SIZE; i++) {
            ipad[i] = (byte) (block[i] ^ 0x36);
            opad[i] = (byte) (block[i] ^ 0x5c);
        }

        byte[] inner = new byte[BLOCK_SIZE + message.length];
        System.arraycopy(ipad, 0, inner, 0, BLOCK_SIZE);
        System.arraycopy(message, 0, inner, BLOCK_SIZE, message.length);
        byte[] innerHash = digest(inner);

        byte[] outer = new byte[BLOCK_SIZE + DIGEST_SIZE];
        System.arraycopy(opad, 0, outer, 0, BLOCK_SIZE);
        System.arraycopy(innerHash, 0, outer, BLOCK_SIZE, DIGEST_SIZE);
        return digest(outer);
    }

    private static int p0(int x) {
        return x ^ Integer.rotateLeft(x, 9) ^ Integer.rotateLeft(x, 17);
    }

    private static int p1(int x) {
        return x ^ Integer.rotateLeft(x, 15) ^ Integer.rotateLeft(x, 23);
    }

    private static int ff(int a, int b, int c, int j) {
        return j < 16 ? (a ^ b ^ c) : ((a & b) | (a & c) | (b & c));
    }

    private static int gg(int e, int f, int g, int j) {
        return j < 16 ? (e ^ f ^ g) : ((e & f) | (~e & g));
    }
}

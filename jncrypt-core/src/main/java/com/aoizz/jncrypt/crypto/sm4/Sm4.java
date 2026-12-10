package com.aoizz.jncrypt.crypto.sm4;

/**
 * 纯 Java 实现的 SM4 分组密码（GB/T 32907-2016）。
 *
 * <p>仅实现分组加解密与 ECB 单块运算，工作模式（CBC/GCM）由上层组装。
 * 无第三方依赖，可在任意 JDK 8+ 环境运行。</p>
 *
 * <p>本类无状态，线程安全。每次加解密都会重新扩展密钥，代价是可接受的
 * 32 次轮密钥计算；如需高频调用可在外层缓存 {@link Sm4Key}。</p>
 */
public final class Sm4 {

    /** 分组长度：16 字节。 */
    public static final int BLOCK_SIZE = 16;

    /** 密钥长度：16 字节。 */
    public static final int KEY_SIZE = 16;

    private static final int ROUNDS = 32;

    /** S 盒。 */
    private static final int[] SBOX = {
            0xd6, 0x90, 0xe9, 0xfe, 0xcc, 0xe1, 0x3d, 0xb7, 0x16, 0xb6, 0x14, 0xc2, 0x28, 0xfb, 0x2c, 0x05,
            0x2b, 0x67, 0x9a, 0x76, 0x2a, 0xbe, 0x04, 0xc3, 0xaa, 0x44, 0x13, 0x26, 0x49, 0x86, 0x06, 0x99,
            0x9c, 0x42, 0x50, 0xf4, 0x91, 0xef, 0x98, 0x7a, 0x33, 0x54, 0x0b, 0x43, 0xed, 0xcf, 0xac, 0x62,
            0xe4, 0xb3, 0x1c, 0xa9, 0xc9, 0x08, 0xe8, 0x95, 0x80, 0xdf, 0x94, 0xfa, 0x75, 0x8f, 0x3f, 0xa6,
            0x47, 0x07, 0xa7, 0xfc, 0xf3, 0x73, 0x17, 0xba, 0x83, 0x59, 0x3c, 0x19, 0xe6, 0x85, 0x4f, 0xa8,
            0x68, 0x6b, 0x81, 0xb2, 0x71, 0x64, 0xda, 0x8b, 0xf8, 0xeb, 0x0f, 0x4b, 0x70, 0x56, 0x9d, 0x35,
            0x1e, 0x24, 0x0e, 0x5e, 0x63, 0x58, 0xd1, 0xa2, 0x25, 0x22, 0x7c, 0x3b, 0x01, 0x21, 0x78, 0x87,
            0xd4, 0x00, 0x46, 0x57, 0x9f, 0xd3, 0x27, 0x52, 0x4c, 0x36, 0x02, 0xe7, 0xa0, 0xc4, 0xc8, 0x9e,
            0xea, 0xbf, 0x8a, 0xd2, 0x40, 0xc7, 0x38, 0xb5, 0xa3, 0xf7, 0xf2, 0xce, 0xf9, 0x61, 0x15, 0xa1,
            0xe0, 0xae, 0x5d, 0xa4, 0x9b, 0x34, 0x1a, 0x55, 0xad, 0x93, 0x32, 0x30, 0xf5, 0x8c, 0xb1, 0xe3,
            0x1d, 0xf6, 0xe2, 0x2e, 0x82, 0x66, 0xca, 0x60, 0xc0, 0x29, 0x23, 0xab, 0x0d, 0x53, 0x4e, 0x6f,
            0xd5, 0xdb, 0x37, 0x45, 0xde, 0xfd, 0x8e, 0x2f, 0x03, 0xff, 0x6a, 0x72, 0x6d, 0x6c, 0x5b, 0x51,
            0x8d, 0x1b, 0xaf, 0x92, 0xbb, 0xdd, 0xbc, 0x7f, 0x11, 0xd9, 0x5c, 0x41, 0x1f, 0x10, 0x5a, 0xd8,
            0x0a, 0xc1, 0x31, 0x88, 0xa5, 0xcd, 0x7b, 0xbd, 0x2d, 0x74, 0xd0, 0x12, 0xb8, 0xe5, 0xb4, 0xb0,
            0x89, 0x69, 0x97, 0x4a, 0x0c, 0x96, 0x77, 0x7e, 0x65, 0xb9, 0xf1, 0x09, 0xc5, 0x6e, 0xc6, 0x84,
            0x18, 0xf0, 0x7d, 0xec, 0x3a, 0xdc, 0x4d, 0x20, 0x79, 0xee, 0x5f, 0x3e, 0xd7, 0xcb, 0x39, 0x48
    };

    /** 系统参数 FK。 */
    private static final int[] FK = {
            0xa3b1bac6, 0x56aa3350, 0x677d9197, 0xb27022dc
    };

    /** 固定参数 CK。 */
    private static final int[] CK = {
            0x00070e15, 0x1c232a31, 0x383f464d, 0x545b6269,
            0x70777e85, 0x8c939aa1, 0xa8afb6bd, 0xc4cbd2d9,
            0xe0e7eef5, 0xfc030a11, 0x181f262d, 0x343b4249,
            0x50575e65, 0x6c737a81, 0x888f969d, 0xa4abb2b9,
            0xc0c7ced5, 0xdce3eaf1, 0xf8ff060d, 0x141b2229,
            0x30373e45, 0x4c535a61, 0x686f767d, 0x848b9299,
            0xa0a7aeb5, 0xbcc3cad1, 0xd8dfe6ed, 0xf4fb0209,
            0x10171e25, 0x2c333a41, 0x484f565d, 0x646b7279
    };

    private Sm4() {
    }

    /** 生成 32 个轮密钥。 */
    static int[] expandKey(byte[] key) {
        if (key.length != KEY_SIZE) {
            throw new IllegalArgumentException("SM4 密钥必须为 16 字节，实际 " + key.length);
        }
        int[] k = new int[4];
        for (int i = 0; i < 4; i++) {
            k[i] = readInt(key, i * 4) ^ FK[i];
        }
        int[] rk = new int[ROUNDS];
        for (int i = 0; i < ROUNDS; i++) {
            int t = k[1] ^ k[2] ^ k[3] ^ CK[i];
            t = tTransform(t);
            k[0] = k[0] ^ t;
            rk[i] = k[0];
            // 轮转 k
            int tmp = k[0];
            k[0] = k[1];
            k[1] = k[2];
            k[2] = k[3];
            k[3] = tmp;
        }
        return rk;
    }

    /** 加密单个分组。in/out 均为 16 字节。 */
    public static void encryptBlock(int[] rk, byte[] in, int inOff, byte[] out, int outOff) {
        int x0 = readInt(in, inOff);
        int x1 = readInt(in, inOff + 4);
        int x2 = readInt(in, inOff + 8);
        int x3 = readInt(in, inOff + 12);

        for (int i = 0; i < ROUNDS; i++) {
            int t = x1 ^ x2 ^ x3 ^ rk[i];
            t = lTransform(t);
            int x4 = x0 ^ t;
            x0 = x1;
            x1 = x2;
            x2 = x3;
            x3 = x4;
        }
        // 反序输出
        writeInt(out, outOff, x3);
        writeInt(out, outOff + 4, x2);
        writeInt(out, outOff + 8, x1);
        writeInt(out, outOff + 12, x0);
    }

    /** 解密单个分组（轮密钥逆序）。 */
    public static void decryptBlock(int[] rk, byte[] in, int inOff, byte[] out, int outOff) {
        int x0 = readInt(in, inOff);
        int x1 = readInt(in, inOff + 4);
        int x2 = readInt(in, inOff + 8);
        int x3 = readInt(in, inOff + 12);

        for (int i = ROUNDS - 1; i >= 0; i--) {
            int t = x1 ^ x2 ^ x3 ^ rk[i];
            t = lTransform(t);
            int x4 = x0 ^ t;
            x0 = x1;
            x1 = x2;
            x2 = x3;
            x3 = x4;
        }
        writeInt(out, outOff, x3);
        writeInt(out, outOff + 4, x2);
        writeInt(out, outOff + 8, x1);
        writeInt(out, outOff + 12, x0);
    }

    /** 线性变换 L（加密/解密轮函数用）。 */
    private static int lTransform(int x) {
        int b = tau(x);
        return b ^ Integer.rotateLeft(b, 2) ^ Integer.rotateLeft(b, 10)
                ^ Integer.rotateLeft(b, 18) ^ Integer.rotateLeft(b, 24);
    }

    /** 线性变换 L'（密钥扩展用）。 */
    private static int tTransform(int x) {
        int b = tau(x);
        return b ^ Integer.rotateLeft(b, 13) ^ Integer.rotateLeft(b, 23);
    }

    /** 非线性变换 τ：逐字节查 S 盒。 */
    private static int tau(int x) {
        return (SBOX[(x >>> 24) & 0xff] << 24)
                | (SBOX[(x >>> 16) & 0xff] << 16)
                | (SBOX[(x >>> 8) & 0xff] << 8)
                | SBOX[x & 0xff];
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 0xff) << 24)
                | ((b[off + 1] & 0xff) << 16)
                | ((b[off + 2] & 0xff) << 8)
                | (b[off + 3] & 0xff);
    }

    private static void writeInt(byte[] b, int off, int v) {
        b[off] = (byte) (v >>> 24);
        b[off + 1] = (byte) (v >>> 16);
        b[off + 2] = (byte) (v >>> 8);
        b[off + 3] = (byte) v;
    }
}

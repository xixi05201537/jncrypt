package com.aoizz.jncrypt.crypto.sm4;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * SM4 标准向量测试。
 *
 * <p>向量来源：GB/T 32907-2016 附录 A。</p>
 */
class Sm4Test {

    private static byte[] hex(String s) {
        s = s.replace(" ", "");
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(String.format("%02x", x & 0xff));
        }
        return sb.toString();
    }

    @Test
    @DisplayName("GB/T 32907 附录 A 单块加密向量")
    void encryptBlockMatchesStandardVector() {
        byte[] key = hex("0123456789abcdeffedcba9876543210");
        byte[] plain = hex("0123456789abcdeffedcba9876543210");
        byte[] expected = hex("681edf34d206965e86b3e94f536e4246");

        int[] rk = Sm4.expandKey(key);
        byte[] out = new byte[16];
        Sm4.encryptBlock(rk, plain, 0, out, 0);

        assertEquals(toHex(expected), toHex(out), "SM4 加密结果必须匹配标准向量");
    }

    @Test
    @DisplayName("GB/T 32907 附录 A 单块解密向量")
    void decryptBlockMatchesStandardVector() {
        byte[] key = hex("0123456789abcdeffedcba9876543210");
        byte[] cipher = hex("681edf34d206965e86b3e94f536e4246");
        byte[] expected = hex("0123456789abcdeffedcba9876543210");

        int[] rk = Sm4.expandKey(key);
        byte[] out = new byte[16];
        Sm4.decryptBlock(rk, cipher, 0, out, 0);

        assertArrayEquals(expected, out);
    }

    @Test
    @DisplayName("GB/T 32907 附录 A 一百万次迭代向量")
    void millionIterationsMatchesStandardVector() {
        byte[] key = hex("0123456789abcdeffedcba9876543210");
        byte[] block = hex("0123456789abcdeffedcba9876543210");
        int[] rk = Sm4.expandKey(key);

        byte[] buf = block.clone();
        byte[] tmp = new byte[16];
        for (int i = 0; i < 1_000_000; i++) {
            Sm4.encryptBlock(rk, buf, 0, tmp, 0);
            byte[] swap = buf;
            buf = tmp;
            tmp = swap;
        }

        assertEquals("595298c7c6fd271f0402f804c33d3f66", toHex(buf),
                "一百万次迭代结果必须匹配标准向量");
    }

    @Test
    @DisplayName("加密后解密可还原原文")
    void roundTrip() {
        byte[] key = hex("0123456789abcdeffedcba9876543210");
        int[] rk = Sm4.expandKey(key);

        byte[] plain = "企业级数据安全组件".getBytes(StandardCharsets.UTF_8);
        int blocks = (plain.length + 15) / 16;
        byte[] padded = new byte[blocks * 16];
        System.arraycopy(plain, 0, padded, 0, plain.length);

        byte[] cipher = new byte[padded.length];
        byte[] out = new byte[padded.length];
        for (int i = 0; i < blocks; i++) {
            Sm4.encryptBlock(rk, padded, i * 16, cipher, i * 16);
        }
        for (int i = 0; i < blocks; i++) {
            Sm4.decryptBlock(rk, cipher, i * 16, out, i * 16);
        }

        byte[] restored = new byte[plain.length];
        System.arraycopy(out, 0, restored, 0, plain.length);
        assertArrayEquals(plain, restored);
    }

    @Test
    @DisplayName("非法密钥长度报错")
    void rejectsInvalidKeyLength() {
        assertThrows(IllegalArgumentException.class, () -> Sm4.expandKey(new byte[15]));
        assertThrows(IllegalArgumentException.class, () -> Sm4.expandKey(new byte[17]));
    }
}

package com.aoizz.jncrypt.crypto.sm4;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** SM3 标准向量测试（GB/T 32905-2016 附录 A）。 */
class Sm3Test {

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(String.format("%02x", x & 0xff));
        }
        return sb.toString();
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("标准向量：abc")
    void standardVectorAbc() {
        assertEquals("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
                toHex(Sm3.digest(utf8("abc"))));
    }

    @Test
    @DisplayName("标准向量：512 位消息")
    void standardVectorLongMessage() {
        String msg = "abcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcdabcd";
        assertEquals("debe9ff92275b8a138604889c18e5a4d6fdb70e5387e5765293dcba39c0c5732",
                toHex(Sm3.digest(utf8(msg))));
    }

    @Test
    @DisplayName("空输入常量")
    void emptyInput() {
        assertEquals("1ab21d8355cfa17f8e61194831e81a8f22bec8c728fefb747ed035eb5082aa2b",
                toHex(Sm3.digest(new byte[0])));
    }

    @Test
    @DisplayName("不同输入产生不同摘要")
    void differentInputsDiffer() {
        assertNotEquals(toHex(Sm3.digest(utf8("a"))), toHex(Sm3.digest(utf8("b"))));
    }

    @Test
    @DisplayName("HMAC 对密钥敏感且可复现")
    void hmacIsKeyedAndStable() {
        byte[] k1 = utf8("key-one");
        byte[] k2 = utf8("key-two");
        byte[] msg = utf8("13812348000");

        byte[] a = Sm3.hmac(k1, msg);
        byte[] b = Sm3.hmac(k1, msg);
        byte[] c = Sm3.hmac(k2, msg);

        assertEquals(toHex(a), toHex(b), "同密钥同消息必须稳定");
        assertNotEquals(toHex(a), toHex(c), "不同密钥必须得到不同结果");
        assertEquals(32, a.length);
    }

    @Test
    @DisplayName("HMAC 支持超长密钥")
    void hmacHandlesLongKey() {
        byte[] longKey = new byte[200];
        for (int i = 0; i < longKey.length; i++) {
            longKey[i] = (byte) i;
        }
        assertEquals(32, Sm3.hmac(longKey, utf8("data")).length);
    }
}

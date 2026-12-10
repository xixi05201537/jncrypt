package com.aoizz.jncrypt.crypto;

import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.enums.FailStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CryptoEngineTest {

    private static final String KEY = "0123456789abcdeffedcba9876543210";
    private CryptoEngine engine;

    @BeforeEach
    void setUp() {
        Map<String, com.aoizz.jncrypt.spi.CryptoAlgorithm> algs = new HashMap<>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        engine = new CryptoEngine(algs, new StaticKeyProvider(KEY, "v1"),
                Sm4CbcAlgorithm.NAME, FailStrategy.RETURN_ORIGINAL);
    }

    @Test
    @DisplayName("加密后解密还原原文")
    void roundTrip() {
        String plain = "110101199001011234";
        String cipher = engine.encrypt(plain, null, null);

        assertNotEquals(plain, cipher);
        assertTrue(cipher.startsWith("ENC$"));
        assertEquals(plain, engine.decrypt(cipher));
    }

    @Test
    @DisplayName("密文带版本与算法前缀，可路由")
    void cipherCarriesMetadata() {
        String cipher = engine.encrypt("13812348000", null, null);
        CipherText ct = CipherText.parse(cipher);

        assertEquals(CipherText.FORMAT_VERSION, ct.formatVersion());
        assertEquals("SM4CBC", ct.algorithm());
        assertEquals("v1", ct.keyVersion());
    }

    @Test
    @DisplayName("随机 IV：同明文两次加密密文不同")
    void randomIvProducesDifferentCipher() {
        String a = engine.encrypt("13812348000", null, null);
        String b = engine.encrypt("13812348000", null, null);

        assertNotEquals(a, b, "随机 IV 下同一明文不应产生相同密文");
        assertEquals(engine.decrypt(a), engine.decrypt(b));
    }

    @Test
    @DisplayName("确定性模式：同明文恒得同密文，支持等值查询")
    void equalModeIsDeterministic() {
        String a = engine.encrypt("13812348000", null, "EQUAL");
        String b = engine.encrypt("13812348000", null, "EQUAL");
        String c = engine.encrypt("13900000000", null, "EQUAL");

        assertEquals(a, b, "EQUAL 模式下同一明文必须得到同一密文");
        assertNotEquals(a, c, "不同明文必须得到不同密文");
        assertEquals("13812348000", engine.decrypt(a));
    }

    @Test
    @DisplayName("幂等：已是密文则跳过加密")
    void encryptIsIdempotent() {
        String once = engine.encrypt("13812348000", null, null);
        String twice = engine.encrypt(once, null, null);

        assertEquals(once, twice, "重复加密不应改变密文");
    }

    @Test
    @DisplayName("非密文原样返回，兼容历史明文")
    void plainTextPassesThrough() {
        assertEquals("历史明文数据", engine.decrypt("历史明文数据"));
        assertEquals("13812348000", engine.decrypt("13812348000"));
    }

    @Test
    @DisplayName("空值原样返回")
    void handlesNullAndEmpty() {
        assertEquals(null, engine.encrypt(null, null, null));
        assertEquals("", engine.encrypt("", null, null));
        assertEquals(null, engine.decrypt(null));
        assertEquals("", engine.decrypt(""));
    }

    @Test
    @DisplayName("密文被篡改时按策略返回原值")
    void corruptedCipherReturnsOriginal() {
        String cipher = engine.encrypt("13812348000", null, null);
        // 破坏 base64 主体
        String corrupted = cipher.substring(0, cipher.length() - 4) + "AAAA";

        assertEquals(corrupted, engine.decrypt(corrupted));
        assertTrue(engine.decryptFailures() > 0, "失败计数器必须递增");
    }

    @Test
    @DisplayName("THROW 策略下解密失败抛异常")
    void throwStrategyPropagates() {
        Map<String, com.aoizz.jncrypt.spi.CryptoAlgorithm> algs = new HashMap<>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        CryptoEngine strict = new CryptoEngine(algs, new StaticKeyProvider(KEY, "v1"),
                Sm4CbcAlgorithm.NAME, FailStrategy.THROW);

        String cipher = strict.encrypt("13812348000", null, null);
        // 用错密钥的引擎解密
        CryptoEngine other = new CryptoEngine(algs,
                new StaticKeyProvider("ffffffffffffffffffffffffffffffff", "v1"),
                Sm4CbcAlgorithm.NAME, FailStrategy.THROW);

        assertThrows(IllegalStateException.class, () -> other.decrypt(cipher));
    }

    @Test
    @DisplayName("密钥轮换：旧版本密文仍可解密")
    void keyRotation() {
        String oldCipher = engine.encrypt("13812348000", null, null);

        Map<String, String> oldKeys = Collections.singletonMap("v1", KEY);
        Map<String, com.aoizz.jncrypt.spi.CryptoAlgorithm> algs = new HashMap<>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        CryptoEngine rotated = new CryptoEngine(algs,
                new StaticKeyProvider("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "v2", oldKeys),
                Sm4CbcAlgorithm.NAME, FailStrategy.RETURN_ORIGINAL);

        assertEquals("13812348000", rotated.decrypt(oldCipher), "v1 密文在 v2 为主密钥时应可解");

        String newCipher = rotated.encrypt("13812348000", null, null);
        assertEquals("v2", CipherText.parse(newCipher).keyVersion());
    }

    @Test
    @DisplayName("UTF-8 中文与 emoji 正确处理")
    void handlesUnicode() {
        for (String s : new String[]{"张三", "北京市朝阳区建国路1号", "用户😀数据", "a"}) {
            assertEquals(s, engine.decrypt(engine.encrypt(s, null, null)), "原文：" + s);
        }
    }

    @Test
    @DisplayName("长文本跨块加解密")
    void handlesLongText() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            sb.append("数据安全");
        }
        String plain = sb.toString();
        assertEquals(plain, engine.decrypt(engine.encrypt(plain, null, null)));
    }

    @Test
    @DisplayName("isCipher 正确识别")
    void isCipherDetection() {
        assertTrue(engine.isCipher(engine.encrypt("x", null, null)));
        assertFalse(engine.isCipher("普通文本"));
        assertFalse(engine.isCipher(""));
        assertFalse(engine.isCipher(null));
        assertFalse(engine.isCipher(123));
        assertFalse(engine.isCipher("ENC"));
        assertFalse(engine.isCipher("enc$1$SM4CBC$v1$xxx"), "前缀大小写敏感");
    }
}

package com.aoizz.jncrypt.crypto;

import com.aoizz.jncrypt.crypto.aes.AesGcmAlgorithm;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.crypto.sm4.Sm4EcbDeterministicAlgorithm;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 预设算法测试。
 *
 * <p>验证内置算法都能正确往返，且各自的特性符合预期。</p>
 */
class AlgorithmPresetTest {

    private static final String KEY = "0123456789abcdeffedcba9876543210";

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(BuiltinAlgorithms.class)
    void authenticatedPresets(BuiltinAlgorithms preset) {
        Map<String, CryptoAlgorithm> algorithms = BuiltinAlgorithms.create();
        CryptoEngine engine = new CryptoEngine(algorithms, new StaticKeyProvider(KEY, "v1"),
                preset.name(), FailStrategy.THROW);
        engine.selfCheck();
        String plain = "中文字段-123";
        String encrypted = engine.encrypt(plain, null, null);
        assertEquals(plain, engine.decrypt(encrypted));
        assertNotEquals(encrypted, engine.encrypt(plain, null, null));
        byte[] body = CipherText.parse(encrypted).body();
        body[body.length - 1] ^= 1;
        String modified = CipherText.format(preset.name(), "v1", new byte[0], body);
        assertThrows(IllegalStateException.class, () -> engine.decrypt(modified));
        if (preset == BuiltinAlgorithms.AESGCMSIV) {
            String equal = engine.encrypt(plain, null, "EQUAL");
            assertEquals(equal, engine.encryptForEquality(plain, null).get(0));
            assertEquals(plain, engine.decrypt(equal));
        } else {
            assertThrows(IllegalArgumentException.class, () -> engine.encrypt(plain, null, "EQUAL"));
            assertThrows(IllegalArgumentException.class, () -> engine.encryptForEquality(plain, null));
        }
    }

    @Test
    void missingPresetCannotFallBackToPlaintext() {
        CryptoEngine engine = engineWith(new Sm4CbcAlgorithm());
        assertThrows(IllegalStateException.class, () -> engine.encrypt("private", "sm4gcm", null));
        assertThrows(IllegalStateException.class, () -> engine.encryptForEquality("private", "AESGCMSIV"));
    }

    private static CryptoEngine engineWith(CryptoAlgorithm alg) {
        Map<String, CryptoAlgorithm> map = new HashMap<>();
        map.put(alg.name(), alg);
        return new CryptoEngine(map, new StaticKeyProvider(KEY, "v1"),
                alg.name(), FailStrategy.RETURN_ORIGINAL);
    }

    @Test
    @DisplayName("SM4-CBC：默认算法，随机 IV，可往返")
    void sm4Cbc() {
        CryptoEngine e = engineWith(new Sm4CbcAlgorithm());

        String plain = "110101199001011234";
        String a = e.encrypt(plain, null, null);
        String b = e.encrypt(plain, null, null);

        assertTrue(a.startsWith("ENC$1$SM4CBC$"), "密文应带算法前缀：" + a);
        assertNotEquals(a, b, "随机 IV：同明文两次加密应不同");
        assertEquals(plain, e.decrypt(a));
        assertEquals(plain, e.decrypt(b));
    }

    @Test
    @DisplayName("SM4 确定性：同明文恒得同密文，支持等值查询")
    void sm4Deterministic() {
        CryptoEngine e = engineWith(new Sm4EcbDeterministicAlgorithm());

        String plain = "13812348000";
        String a = e.encrypt(plain, null, null);
        String b = e.encrypt(plain, null, null);

        assertEquals(a, b, "确定性算法：同明文必须得到同密文");
        assertEquals(plain, e.decrypt(a));

        String c = e.encrypt("13900000000", null, null);
        assertNotEquals(a, c, "不同明文必须得到不同密文");
    }

    @Test
    @DisplayName("AES-256-GCM：可往返，带完整性校验")
    void aesGcm() {
        CryptoEngine e = engineWith(new AesGcmAlgorithm());

        String plain = "zhangsan@example.com";
        String cipher = e.encrypt(plain, null, null);

        assertTrue(cipher.startsWith("ENC$1$AESGCM$"), "密文应带算法前缀：" + cipher);
        assertEquals(plain, e.decrypt(cipher));
    }

    @Test
    @DisplayName("AES-GCM 能检测密文篡改（这是它相对 CBC 的优势）")
    void aesGcmDetectsTampering() {
        CryptoEngine strict = newEngine(new AesGcmAlgorithm(), FailStrategy.THROW);

        String cipher = strict.encrypt("sensitive-data", null, null);

        // 篡改 base64 主体中的一个字符
        char[] chars = cipher.toCharArray();
        int idx = chars.length - 5;
        chars[idx] = chars[idx] == 'A' ? 'B' : 'A';
        String tampered = new String(chars);

        assertThrows(IllegalStateException.class, () -> strict.decrypt(tampered),
                "GCM 的认证标签应能发现篡改，而不是解出乱码");
    }

    @Test
    @DisplayName("不同算法互不干扰：同一引擎内按需选择")
    void multipleAlgorithmsCoexist() {
        Map<String, CryptoAlgorithm> map = new HashMap<>();
        map.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        map.put(Sm4EcbDeterministicAlgorithm.NAME, new Sm4EcbDeterministicAlgorithm());
        map.put(AesGcmAlgorithm.NAME, new AesGcmAlgorithm());

        CryptoEngine e = new CryptoEngine(map, new StaticKeyProvider(KEY, "v1"),
                Sm4CbcAlgorithm.NAME, FailStrategy.RETURN_ORIGINAL);

        String plain = "test-value";
        String c1 = e.encrypt(plain, "SM4CBC", null);
        String c2 = e.encrypt(plain, "SM4DET", null);
        String c3 = e.encrypt(plain, "AESGCM", null);

        assertTrue(c1.contains("SM4CBC"));
        assertTrue(c2.contains("SM4DET"));
        assertTrue(c3.contains("AESGCM"));

        // 解密时按前缀里的算法自动路由，不需要调用方指定
        assertEquals(plain, e.decrypt(c1));
        assertEquals(plain, e.decrypt(c2));
        assertEquals(plain, e.decrypt(c3));
    }

    @Test
    @DisplayName("自定义算法：实现接口即可接入")
    void customAlgorithm() {
        // 一个刻意简单的「算法」，验证 SPI 扩展点真的可用
        CryptoAlgorithm reverse = new CryptoAlgorithm() {
            @Override
            public String name() {
                return "REVERSE";
            }

            @Override
            public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
                byte[] out = new byte[plain.length];
                for (int i = 0; i < plain.length; i++) {
                    out[i] = plain[plain.length - 1 - i];
                }
                return out;
            }

            @Override
            public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
                return encrypt(cipher, key, iv);
            }

            @Override
            public int ivLength() {
                return 0;
            }

            @Override
            public boolean deterministic() {
                return true;
            }
        };

        CryptoEngine e = engineWith(reverse);
        String cipher = e.encrypt("abcdef", null, null);

        assertTrue(cipher.startsWith("ENC$1$REVERSE$"));
        assertEquals("abcdef", e.decrypt(cipher), "自定义算法应正常工作");
    }

    private static CryptoEngine newEngine(CryptoAlgorithm alg, FailStrategy strategy) {
        Map<String, CryptoAlgorithm> map = new HashMap<>();
        map.put(alg.name(), alg);
        return new CryptoEngine(map, new StaticKeyProvider(KEY, "v1"),
                alg.name(), strategy);
    }
}

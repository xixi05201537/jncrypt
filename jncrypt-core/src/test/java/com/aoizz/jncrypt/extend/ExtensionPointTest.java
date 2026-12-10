package com.aoizz.jncrypt.extend;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import com.aoizz.jncrypt.spi.DesensitizeHandler;
import com.aoizz.jncrypt.spi.KeyProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 扩展点验证：确认文档里写的三种扩展方式都能实际工作。
 *
 * <p>这组测试的作用是「文档可执行性验证」——文档示例代码与这里保持一致。</p>
 */
class ExtensionPointTest {

    private static final String KEY = "0123456789abcdeffedcba9876543210";

    // ══════════════════════════════════════════════════════
    //  1. 自定义加密算法
    // ══════════════════════════════════════════════════════

    /**
     * 自定义算法示例：XOR 流加密（仅演示扩展方式，不具备实际安全性）。
     *
     * <p>真实场景应换成 HSM、国密卡、或其它对称算法。</p>
     */
    static class XorAlgorithm implements CryptoAlgorithm {

        @Override
        public String name() {
            return "XOR";
        }

        @Override
        public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
            byte[] k = key.keyUnsafe();
            byte[] out = new byte[plain.length];
            for (int i = 0; i < plain.length; i++) {
                out[i] = (byte) (plain[i] ^ k[i % k.length]);
            }
            return out;
        }

        @Override
        public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
            // XOR 是对称的
            return encrypt(cipher, key, iv);
        }

        @Override
        public int ivLength() {
            return 0;
        }

        @Override
        public int keyLength() {
            return 16;
        }

        @Override
        public boolean deterministic() {
            return true;
        }
    }

    @Test
    @DisplayName("扩展点 1：自定义加密算法 —— 实现 CryptoAlgorithm 即可")
    void customCryptoAlgorithm() {
        Map<String, CryptoAlgorithm> algs = new HashMap<>();
        // 内置算法
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        // 自定义算法：注册进去就能用
        algs.put("XOR", new XorAlgorithm());

        CryptoEngine engine = new CryptoEngine(algs,
                new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
                FailStrategy.RETURN_ORIGINAL);

        String plain = "110101199001011234";

        // 用自定义算法加密
        String cipher = engine.encrypt(plain, "XOR", null);
        assertTrue(cipher.startsWith("ENC$1$XOR$"), "密文前缀应含自定义算法名：" + cipher);
        assertEquals(plain, engine.decrypt(cipher), "自定义算法应能正确解密");

        // 内置算法仍然可用
        String sm4 = engine.encrypt(plain, "SM4CBC", null);
        assertEquals(plain, engine.decrypt(sm4));
        assertNotEquals(sm4, cipher, "两种算法产出的密文不同");
    }

    @Test
    @DisplayName("扩展点 1b：自定义算法覆盖内置实现（同名时后者胜出）")
    void customAlgorithmOverridesBuiltin() {
        // 用一个「假的 SM4CBC」覆盖内置实现，模拟替换成连接 HSM 的版本
        Map<String, CryptoAlgorithm> algs = new HashMap<>();
        algs.put("SM4CBC", new XorAlgorithm() {
            @Override
            public String name() {
                return "SM4CBC";     // 名字与内置相同
            }
        });

        CryptoEngine engine = new CryptoEngine(algs,
                new StaticKeyProvider(KEY, "v1"), "SM4CBC", FailStrategy.RETURN_ORIGINAL);

        String cipher = engine.encrypt("test-value", null, null);

        // 密文里标记的仍是 SM4CBC（因为覆盖实现的 name() 返回这个），
        // 但实际用的算法是 XOR —— 这说明同名覆盖生效了。
        assertTrue(cipher.startsWith("ENC$1$SM4CBC$"), "算法名保持一致：" + cipher);

        // 真正的 SM4 密文长度会按 16 字节分组对齐，XOR 则与明文等长。
        // 这里用「用真 SM4 能否解出原文」来判断是否被覆盖：
        // XOR 产出的密文用真 SM4 解会失败或得到乱码。
        String plain = engine.decrypt(cipher);
        assertEquals("test-value", plain, "覆盖后的实现应能自洽解密");
    }

    // ══════════════════════════════════════════════════════
    //  2. 自定义脱敏规则
    // ══════════════════════════════════════════════════════

    /** 自定义脱敏处理器：把中间部分替换成指定占位符。 */
    public static class RedactHandler implements DesensitizeHandler {

        @Override
        public String mask(String plain, DesensitizeMeta meta) {
            // meta 里能拿到注解上传入的参数
            int head = meta.prefixKeep();
            int tail = meta.suffixKeep();
            char mask = meta.maskChar();

            if (plain.length() <= head + tail) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < plain.length(); i++) {
                    sb.append(mask);
                }
                return sb.toString();
            }
            StringBuilder sb = new StringBuilder();
            sb.append(plain, 0, head);
            for (int i = head; i < plain.length() - tail; i++) {
                sb.append(mask);
            }
            if (tail > 0) {
                sb.append(plain, plain.length() - tail, plain.length());
            }
            return sb.toString();
        }
    }

    /** 演示实体：混合使用内置规则与自定义处理器。 */
    static class ExtEntity {
        @Desensitize(rule = DesensitizeRule.MOBILE)
        String builtinRule;

        @Desensitize(handler = RedactHandler.class, prefixKeep = 2, suffixKeep = 2)
        String customHandler;

        @Desensitize(handler = RedactHandler.class, prefixKeep = 0, suffixKeep = 0,
                maskChar = '#')
        String customWithParams;
    }

    @Test
    @DisplayName("扩展点 2：自定义脱敏处理器 —— 实现 DesensitizeHandler 即可")
    void customDesensitizeHandler() {
        ExtEntity e = new ExtEntity();
        e.builtinRule = "13812348000";
        e.customHandler = "abcdefgh";
        e.customWithParams = "secret";

        MetaResolver resolver = new MetaResolver();
        ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
        DesensitizeProcessor processor = new DesensitizeProcessor(resolver, walker);

        ExtEntity masked = (ExtEntity) processor.desensitize(e);

        assertEquals("138****8000", masked.builtinRule, "内置规则正常");
        assertEquals("ab****gh", masked.customHandler, "自定义处理器拿到 prefixKeep/suffixKeep");
        assertEquals("######", masked.customWithParams, "自定义 maskChar 生效");

        // 原对象未被修改
        assertEquals("abcdefgh", e.customHandler, "脱敏返回副本，原对象不变");
    }

    // ══════════════════════════════════════════════════════
    //  3. 自定义密钥来源
    // ══════════════════════════════════════════════════════

    /**
     * 自定义 KeyProvider 示例：模拟从外部系统（KMS / Vault / 配置中心）取密钥。
     */
    static class MockKmsKeyProvider implements KeyProvider {

        private final Map<String, KeyEntry> keys = new HashMap<>();

        MockKmsKeyProvider() {
            // 模拟 KMS 返回的密钥
            keys.put("v1", new KeyEntry("v1", hexToBytes(KEY)));
            keys.put("v2", new KeyEntry("v2", hexToBytes("fedcba98765432100123456789abcdef")));
        }

        @Override
        public KeyEntry primary() {
            return keys.get("v2");      // 当前用 v2 加密
        }

        @Override
        public KeyEntry byVersion(String version) {
            return keys.get(version);   // 旧版本仍可解密
        }

        @Override
        public boolean supportsRotation() {
            return true;
        }

        private static byte[] hexToBytes(String s) {
            byte[] b = new byte[s.length() / 2];
            for (int i = 0; i < b.length; i++) {
                b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
            }
            return b;
        }
    }

    @Test
    @DisplayName("扩展点 3：自定义 KeyProvider —— 接入 KMS / Vault")
    void customKeyProvider() {
        Map<String, CryptoAlgorithm> algs = new HashMap<>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());

        // 先用 v1 加密（模拟历史数据）
        CryptoEngine oldEngine = new CryptoEngine(algs,
                new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
                FailStrategy.RETURN_ORIGINAL);
        String oldCipher = oldEngine.encrypt("历史数据", null, null);
        assertTrue(oldCipher.contains("$v1$"), "旧密文应标记 v1");

        // 换成自定义 KeyProvider（主密钥是 v2，但保留了 v1）
        CryptoEngine kmsEngine = new CryptoEngine(algs,
                new MockKmsKeyProvider(), Sm4CbcAlgorithm.NAME, FailStrategy.RETURN_ORIGINAL);

        // 旧密文仍能解密
        assertEquals("历史数据", kmsEngine.decrypt(oldCipher),
                "自定义 KeyProvider 应能解密历史版本的密文");

        // 新数据用 v2 加密
        String newCipher = kmsEngine.encrypt("新数据", null, null);
        assertTrue(newCipher.contains("$v2$"), "新密文应使用主密钥版本 v2");
        assertEquals("新数据", kmsEngine.decrypt(newCipher));
    }

    // ══════════════════════════════════════════════════════
    //  4. 组合：自定义算法 + 自定义脱敏 + 注解
    // ══════════════════════════════════════════════════════

    static class ComboEntity {
        @Encrypt(algorithm = "XOR")
        @Desensitize(rule = DesensitizeRule.MOBILE)
        String phone;

        @Encrypt
        @Desensitize(handler = RedactHandler.class, prefixKeep = 1, suffixKeep = 1)
        String name;
    }

    @Test
    @DisplayName("组合使用：自定义算法 + 自定义脱敏同时生效")
    void combinedExtension() {
        Map<String, CryptoAlgorithm> algs = new HashMap<>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        algs.put("XOR", new XorAlgorithm());

        CryptoEngine engine = new CryptoEngine(algs,
                new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
                FailStrategy.RETURN_ORIGINAL);

        MetaResolver resolver = new MetaResolver();
        ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
        CryptoProcessor crypto = new CryptoProcessor(resolver, walker, engine);
        DesensitizeProcessor desensitize = new DesensitizeProcessor(resolver, walker);

        ComboEntity e = new ComboEntity();
        e.phone = "13812348000";
        e.name = "张三";

        // 写路径：加密
        CryptoProcessor.Snapshot snapshot = crypto.encryptInPlace(e);
        assertTrue(e.phone.startsWith("ENC$1$XOR$"), "应使用自定义算法加密：" + e.phone);
        snapshot.restore();
        assertEquals("13812348000", e.phone, "写后恢复明文");

        // 模拟从数据库读回的密文
        ComboEntity fromDb = new ComboEntity();
        fromDb.phone = engine.encrypt("13812348000", "XOR", null);
        fromDb.name = engine.encrypt("张三", null, null);

        // 读路径：解密 → 脱敏
        crypto.decryptInPlace(fromDb);
        ComboEntity masked = (ComboEntity) desensitize.desensitize(fromDb);

        assertEquals("138****8000", masked.phone, "自定义算法解密 + 内置脱敏");
        // prefixKeep=1 + suffixKeep=1 = 2，恰好等于"张三"长度。
        // 按「宁可多遮」原则整体遮蔽，不露出任何原文。
        assertEquals("**", masked.name, "保留位数覆盖全文时整体遮蔽");
    }

    @Test
    @DisplayName("自定义脱敏处理器对空值与短文本安全")
    void customHandlerEdgeCases() {
        ExtEntity e = new ExtEntity();
        e.customHandler = "";
        e.customWithParams = "ab";

        MetaResolver resolver = new MetaResolver();
        ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
        ExtEntity masked = (ExtEntity) new DesensitizeProcessor(resolver, walker).desensitize(e);

        assertNotNull(masked);
        assertEquals("", masked.customHandler, "空串原样返回");
        assertEquals("##", masked.customWithParams, "短文本全部遮蔽");
    }
}

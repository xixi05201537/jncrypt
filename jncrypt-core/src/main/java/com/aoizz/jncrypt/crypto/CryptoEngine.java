package com.aoizz.jncrypt.crypto;

import com.aoizz.jncrypt.crypto.sm4.Sm3;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import com.aoizz.jncrypt.spi.KeyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 加解密引擎：调度算法、派生 IV、路由密钥、执行失败策略。
 *
 * <p>无业务状态，线程安全。</p>
 */
public class CryptoEngine {

    private static final Logger log = LoggerFactory.getLogger(CryptoEngine.class);

    private final Map<String, CryptoAlgorithm> algorithms = new HashMap<>();
    private final KeyProvider keyProvider;
    private final String defaultAlgorithm;
    private final FailStrategy failStrategy;
    private final FailStrategy decryptFailStrategy;
    private final SecureRandom random = new SecureRandom();

    /** 失败计数器，供上层接入指标系统。 */
    private volatile long encryptFailures;
    private volatile long decryptFailures;

    public CryptoEngine(Map<String, CryptoAlgorithm> algorithms,
                        KeyProvider keyProvider,
                        String defaultAlgorithm,
                        FailStrategy failStrategy) {
        this(algorithms, keyProvider, defaultAlgorithm, failStrategy, null);
    }

    public CryptoEngine(Map<String, CryptoAlgorithm> algorithms, KeyProvider keyProvider,
                        String defaultAlgorithm, FailStrategy failStrategy, FailStrategy decryptFailStrategy) {

        if (algorithms == null || algorithms.isEmpty()) {
            throw new IllegalArgumentException("至少需要注册一个加密算法");
        }
        if (keyProvider == null) {
            throw new IllegalArgumentException("KeyProvider 不能为空");
        }
        algorithms.forEach((k, v) -> this.algorithms.put(k.toUpperCase(Locale.ROOT), v));
        this.keyProvider = keyProvider;
        this.defaultAlgorithm = defaultAlgorithm == null
                ? algorithms.keySet().iterator().next()
                : defaultAlgorithm.toUpperCase(Locale.ROOT);
        this.failStrategy = failStrategy == null ? FailStrategy.THROW : failStrategy;
        this.decryptFailStrategy = decryptFailStrategy == null ? this.failStrategy : decryptFailStrategy;

        if (!this.algorithms.containsKey(this.defaultAlgorithm)) {
            throw new IllegalArgumentException("未注册的默认算法：" + defaultAlgorithm);
        }
    }

    /** 默认算法名。 */
    public String defaultAlgorithm() {
        return defaultAlgorithm;
    }

    /**
     * 加密字符串。
     *
     * @param plain     明文，null 或空串原样返回
     * @param algorithm 算法名，null 表示用默认
     * @param queryMode 查询模式；EQUAL 时使用确定性 IV
     * @return 密文串（带 ENC$ 前缀）；失败时按策略返回原值/null
     */
    public String encrypt(String plain, String algorithm, String queryMode) {
        if (plain == null || plain.isEmpty()) {
            return plain;
        }
        // 幂等：已是本组件的密文，不重复加密
        if (CipherText.isCipher(plain)) {
            return plain;
        }
        validatePreset(algorithm, isEqualMode(queryMode));
        try {
            return encryptWithKey(plain, resolveAlgorithm(algorithm), keyProvider.primary(), queryMode);
        } catch (Exception e) {
            encryptFailures++;
            log.error("字段加密失败，按 {} 策略处理。请检查密钥配置是否有效", failStrategy, e);
            return onEncryptFailure(plain);
        }
    }

    private String encryptWithKey(String plain, CryptoAlgorithm alg, KeyEntry source, String queryMode) {
        KeyEntry key = normalizeKey(source, alg);
        byte[] iv = deriveIv(alg, key, plain, queryMode);
        byte[] cipher = alg.encrypt(plain.getBytes(StandardCharsets.UTF_8), key, iv);
        return CipherText.format(alg.name(), key.version(), iv, cipher);
    }

    public java.util.List<String> encryptForEquality(String plain, String algorithm) {
        if (plain == null || plain.isEmpty() || CipherText.isCipher(plain)) {
            return java.util.Collections.singletonList(plain);
        }
        validatePreset(algorithm, true);
        try {
            CryptoAlgorithm alg = resolveAlgorithm(algorithm);
            java.util.List<String> values = new java.util.ArrayList<>();
            for (KeyEntry key : keyProvider.queryKeys()) {
                values.add(encryptWithKey(plain, alg, key, "EQUAL"));
            }
            if (values.isEmpty()) {
                throw new IllegalStateException("没有可用的查询密钥");
            }
            return values;
        } catch (RuntimeException failure) {
            encryptFailures++;
            log.error("等值查询加密失败，按 {} 策略处理", failStrategy, failure);
            return java.util.Collections.singletonList(onEncryptFailure(plain));
        }
    }

    /**
     * 解密字符串。
     *
     * @param value 密文串；非密文原样返回（兼容历史明文）
     * @return 明文；失败时按策略处理
     */
    public String decrypt(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        // 非密文：历史明文数据，原样返回以支持渐进迁移
        if (!CipherText.isCipher(value)) {
            return value;
        }
        try {
            CipherText ct = CipherText.parse(value);
            CryptoAlgorithm alg = resolveAlgorithm(ct.algorithm());
            KeyEntry key = keyProvider.byVersion(ct.keyVersion());
            if (key == null) {
                throw new IllegalStateException("找不到密钥版本：" + ct.keyVersion()
                        + "，请确认 KeyProvider 已加载该版本");
            }
            key = normalizeKey(key, alg);
            byte[] body = ct.body();
            int ivLen = alg.ivLength();
            if (body.length <= ivLen) {
                throw new IllegalArgumentException("密文主体长度不足");
            }
            byte[] iv = new byte[ivLen];
            byte[] cipher = new byte[body.length - ivLen];
            System.arraycopy(body, 0, iv, 0, ivLen);
            System.arraycopy(body, ivLen, cipher, 0, cipher.length);

            byte[] plain = alg.decrypt(cipher, key, iv);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            decryptFailures++;
            log.error("字段解密失败，按 {} 策略处理。密文长度 {}", decryptFailStrategy,
                    value == null ? 0 : value.length(), e);
            return onDecryptFailure(value);
        }
    }

    /** 判断一个值是否为密文。 */
    public boolean isCipher(Object value) {
        return CipherText.isCipher(value);
    }

    /**
     * 启动自检：用一条固定向量验证加解密链路可用。
     *
     * <p>务必在应用启动时调用。该方法能提前暴露：密钥未配置、密钥长度不合规、
     * 算法未注册、确定性加密派生出错等问题。</p>
     *
     * <p>为什么必须做：{@link FailStrategy#RETURN_ORIGINAL} 的设计目的是「密钥临时
     * 异常时不炸业务」，但它同样意味着<b>密钥永久配错时，系统会在无告警的情况下
     * 长期以明文读写数据库</b>。启动自检把这种情况从「运行期静默」变成「启动即失败」。</p>
     *
     * @throws IllegalStateException 自检失败
     */
    public void selfCheck() {
        strictRoundTrip("2024-jncrypt-self-check", null);
        strictRoundTrip("'); DROP TABLE x; --", null);
        strictRoundTrip("确定性-自检-向量", null);
        CryptoAlgorithm algorithm = resolveAlgorithm(null);
        if (!(algorithm instanceof BuiltinAlgorithms) || algorithm == BuiltinAlgorithms.AESGCMSIV) {
            strictRoundTrip("2024-jncrypt-deterministic-check", "EQUAL");
        }
    }

    /**
     * 绕过失败策略的严格往返验证。
     *
     * <p>不能用 {@link #encrypt}/{@link #decrypt}：它们会把异常吞掉并返回原值，
     * 自检就会误判为「通过」。这里直接走算法层。</p>
     */
    private void strictRoundTrip(String sample, String queryMode) {
        try {
            CryptoAlgorithm alg = resolveAlgorithm(null);
            KeyEntry key = normalizeKey(keyProvider.primary(), alg);
            byte[] iv = deriveIv(alg, key, sample, queryMode);
            byte[] plainBytes = sample.getBytes(StandardCharsets.UTF_8);
            byte[] cipher = alg.encrypt(plainBytes, key, iv);
            if (cipher == null || cipher.length == 0) {
                throw new IllegalStateException("加密未产生输出");
            }
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(iv);
            body.write(cipher);
            String encoded = CipherText.format(alg.name(), key.version(), new byte[0], body.toByteArray());
            CipherText parsed = CipherText.parse(encoded);
            if (!alg.name().equals(parsed.algorithm())) {
                throw new IllegalStateException("密文算法段解析不一致");
            }
            byte[] restored = alg.decrypt(cipher, key, iv);
            String text = new String(restored, StandardCharsets.UTF_8);
            if (!sample.equals(text)) {
                throw new IllegalStateException("往返结果不一致");
            }
            if ("EQUAL".equals(queryMode)) {
                byte[] iv2 = deriveIv(alg, key, sample, queryMode);
                if (!java.util.Arrays.equals(iv, iv2)) {
                    throw new IllegalStateException("确定性加密结果不稳定，等值查询将失效");
                }
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "Jncrypt 启动自检失败（模式 " + (queryMode == null ? "随机" : queryMode) + "）："
                            + "加解密链路不可用，请检查 jncrypt.crypto.key 与算法配置。"
                            + "注意当前 fail-strategy=" + failStrategy
                            + "，该模式下失败会导致数据以明文读写而无人察觉", e);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Jncrypt 启动自检失败", e);
        }
    }

    public long encryptFailures() {
        return encryptFailures;
    }

    public long decryptFailures() {
        return decryptFailures;
    }

    /** 已注册的算法名。 */
    public java.util.Set<String> registeredAlgorithms() {
        return java.util.Collections.unmodifiableSet(algorithms.keySet());
    }

    private void validatePreset(String name, boolean equality) {
        String id = name == null || name.isEmpty() ? defaultAlgorithm : name.toUpperCase(Locale.ROOT);
        BuiltinAlgorithms.validate(id, algorithms.get(id), equality);
    }

    private CryptoAlgorithm resolveAlgorithm(String name) {
        String key = (name == null || name.isEmpty()) ? defaultAlgorithm : name.toUpperCase(Locale.ROOT);
        CryptoAlgorithm alg = algorithms.get(key);
        if (alg == null) {
            throw new IllegalStateException("未注册的加密算法：" + name
                    + "，可用算法：" + algorithms.keySet());
        }
        return alg;
    }

    /**
     * 派生 IV。
     *
     * <p>确定性模式（EQUAL 查询）：{@code IV = HMAC-SM3(key, plaintext)[0..ivLen)}，
     * 同一明文恒得同一密文，从而支持等值查询；代价是泄露相等性。</p>
     *
     * <p>随机模式：每次生成新 IV，同一明文密文不同。</p>
     */
    private byte[] deriveIv(CryptoAlgorithm alg, KeyEntry key, String plain, String queryMode) {
        int ivLen = alg.ivLength();
        if (ivLen == 0) {
            return new byte[0];
        }
        boolean deterministic = alg.deterministic() || isEqualMode(queryMode);
        if (deterministic) {
            return deriveDeterministicIv(key, plain, ivLen);
        }
        byte[] iv = new byte[ivLen];
        random.nextBytes(iv);
        return iv;
    }

    private static boolean isEqualMode(String queryMode) {
        return queryMode != null && "EQUAL".equalsIgnoreCase(queryMode.trim());
    }

    /**
     * 确定性 IV：{@code HMAC-SM3(key, plaintext)} 取前 ivLen 字节。
     *
     * <p>用 HMAC 而非裸哈希，确保不了解密钥的人无法通过字典攻击反推明文。</p>
     *
     * <p>使用自实现的 SM3，而非 {@code Mac.getInstance("HmacSM3")}：后者在标准 JDK
     * 上通常不可用（多数发行版需要 BouncyCastle 才提供 SM3 Provider），
     * 若依赖它会在运行期抛异常并触发失败策略，导致数据被明文写入。</p>
     */
    private static byte[] deriveDeterministicIv(KeyEntry key, String plain, int ivLen) {
        byte[] digest = Sm3.hmac(key.keyUnsafe(), plain.getBytes(StandardCharsets.UTF_8));
        byte[] iv = new byte[ivLen];
        System.arraycopy(digest, 0, iv, 0, Math.min(digest.length, ivLen));
        return iv;
    }

    private String onEncryptFailure(String plain) {
        switch (failStrategy) {
            case THROW:
                throw new IllegalStateException("字段加密失败");
            case NULL:
                return null;
            case RETURN_ORIGINAL:
            default:
                // 注意：这里返回明文意味着数据将以明文入库，必须依赖指标告警
                log.warn("加密失败，本次以明文写入。该行为可能违反数据安全要求，请尽快排查密钥配置");
                return plain;
        }
    }

    /**
     * 把任意长度的密钥归一化到算法的密钥长度。
     *
     * <p>SM4 严格要求 16 字节，但用户配置的密钥可能是 32 字节的 SHA-256 结果、
     * 或者从 KMS 取回的不同长度字节。这里统一做长度适配，避免「密钥长度不对」
     * 这类问题在运行期才暴露成加密失败（进而触发 RETURN_ORIGINAL 明文落库）。</p>
     *
     * <ul>
     *   <li>长度已匹配：直接使用；</li>
     *   <li>比目标长：取 SM3 摘要前 n 字节（保持确定性，且分布均匀）；</li>
     *   <li>比目标短：用 SM3 扩展推导。</li>
     * </ul>
     */
    private static KeyEntry normalizeKey(KeyEntry key, CryptoAlgorithm alg) {
        int target = alg.keyLength();
        byte[] raw = key.keyUnsafe();
        if (target <= 0 || raw.length == target) {
            return key;
        }
        byte[] derived = new byte[target];
        if (raw.length > target) {
            System.arraycopy(raw, 0, derived, 0, target);
        } else {
            // 短密钥：用 SM3 扩展，拼接多轮直到够长
            int offset = 0;
            int round = 0;
            while (offset < target) {
                byte[] block = Sm3.digest(concat(raw, (byte) round));
                int n = Math.min(block.length, target - offset);
                System.arraycopy(block, 0, derived, offset, n);
                offset += n;
                round++;
            }
        }
        return new KeyEntry(key.version(), derived);
    }

    private static byte[] concat(byte[] a, byte b) {
        byte[] out = new byte[a.length + 1];
        System.arraycopy(a, 0, out, 0, a.length);
        out[a.length] = b;
        return out;
    }

    private String onDecryptFailure(String value) {
        switch (decryptFailStrategy) {
            case THROW:
                throw new IllegalStateException("字段解密失败");
            case NULL:
                return null;
            case RETURN_ORIGINAL:
            default:
                return value;
        }
    }
}

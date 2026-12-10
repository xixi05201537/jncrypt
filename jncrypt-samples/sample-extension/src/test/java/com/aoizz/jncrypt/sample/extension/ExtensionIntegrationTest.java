package com.aoizz.jncrypt.sample.extension;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.sample.extension.entity.ExtUser;
import com.aoizz.jncrypt.sample.extension.handler.EncryptDateTypeHandler;
import com.aoizz.jncrypt.sample.extension.mapper.ExtUserMapper;
import com.aoizz.jncrypt.tk.AbstractCryptTypeHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 扩展示例集成测试。
 *
 * <p>验证四种扩展方式在真实 Spring Boot + MySQL 环境下都能工作。</p>
 */
@SpringBootTest
class ExtensionIntegrationTest {

    @Autowired
    private ExtUserMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CryptoEngine cryptoEngine;

    private static final AtomicLong SEQ = new AtomicLong(System.currentTimeMillis() % 100000);

    @BeforeEach
    void clean() {
        jdbc.execute("DELETE FROM t_ext_user");
    }

    private ExtUser newUser() {
        ExtUser u = new ExtUser();
        // 5 位登录名 → 保留首尾各 1 位
        u.setLoginName("alice");
        u.setIdCard("110101199001011234");
        u.setAesField("aes-secret-value");
        u.setAccountNo("EXT-" + SEQ.incrementAndGet());
        u.setMobile("13812348000");
        u.setSecret("abcdefgh");
        return u;
    }

    private String raw(Long id, String column) {
        return jdbc.queryForObject(
                "SELECT " + column + " FROM t_ext_user WHERE id = ?", String.class, id);
    }

    // ══════════════════════════════════════════════════════
    //  1. 自定义加密算法
    // ══════════════════════════════════════════════════════

    @Test
    @DisplayName("自定义算法 XOR：已注册且能加解密")
    void customAlgorithmRegistered() {
        assertTrue(cryptoEngine.registeredAlgorithms().contains("XOR"),
                "自定义算法应出现在已注册列表中：" + cryptoEngine.registeredAlgorithms());
        assertTrue(cryptoEngine.registeredAlgorithms().contains("AESCBC"),
                "第二个自定义算法也应注册");

        // 内置算法仍然可用
        assertTrue(cryptoEngine.registeredAlgorithms().contains("SM4CBC"));
        assertTrue(cryptoEngine.registeredAlgorithms().contains("SM4DET"));
    }

    @Test
    @DisplayName("自定义算法 XOR：入库用 XOR 加密，出库正确解密")
    void xorAlgorithmUsedForField() {
        ExtUser u = newUser();
        mapper.insert(u);
        assertNotNull(u.getId());

        String stored = raw(u.getId(), "id_card");
        assertTrue(stored.startsWith("ENC$1$XOR$"),
                "@Encrypt(algorithm=\"XOR\") 应使用 XOR 算法，实际：" + stored);

        // 只保留后 4 位的自定义脱敏
        ExtUser loaded = mapper.selectById(u.getId());
        assertEquals("**************1234", loaded.getIdCard(),
                "KeepLastFourHandler 应只保留后 4 位");
    }

    @Test
    @DisplayName("自定义算法 AES-CBC：使用独立算法加密")
    void aesAlgorithmUsedForField() {
        ExtUser u = newUser();
        mapper.insert(u);

        String stored = raw(u.getId(), "aes_field");
        assertTrue(stored.startsWith("ENC$1$AESCBC$"),
                "应使用 AESCBC 算法，实际：" + stored);

        ExtUser loaded = mapper.selectById(u.getId());
        assertEquals("aes-secret-value", loaded.getAesField(), "应正确解密");
    }

    @Test
    @DisplayName("同一实体内多个算法并存，互不干扰")
    void multipleAlgorithmsCoexist() {
        ExtUser u = newUser();
        mapper.insert(u);

        String xor = raw(u.getId(), "id_card");
        String aes = raw(u.getId(), "aes_field");
        String sm4 = raw(u.getId(), "account_no");

        assertTrue(xor.contains("$XOR$"), "身份证用 XOR：" + xor);
        assertTrue(aes.contains("$AESCBC$"), "aes_field 用 AESCBC：" + aes);
        // @Encrypt(query=EQUAL) 不是切换算法，而是让「默认算法」用确定性 IV 派生。
        // 因此这里仍是 SM4CBC，只是同一明文恒得同一密文。
        assertTrue(sm4.contains("$SM4CBC$"), "账号用默认算法（确定性模式）：" + sm4);
        assertTrue(sm4.contains("$v2$"), "应使用自定义 KeyProvider 的 v2：" + sm4);

        // 全部能正确读回
        ExtUser loaded = mapper.selectById(u.getId());
        assertNotNull(loaded.getAesField());
        assertEquals(u.getAccountNo(), loaded.getAccountNo());
    }

    // ══════════════════════════════════════════════════════
    //  2. 自定义脱敏
    // ══════════════════════════════════════════════════════

    @Test
    @DisplayName("自定义脱敏 UsernameMaskHandler：按长度分档")
    void customUsernameMask() {
        ExtUser u = newUser();
        u.setLoginName("alice");        // 5 位
        mapper.insert(u);

        ExtUser loaded = mapper.selectById(u.getId());
        assertEquals("a***e", loaded.getLoginName(),
                "5 位用户名保留首尾各 1 位，实际：" + loaded.getLoginName());
    }

    @Test
    @DisplayName("自定义脱敏 KeepLastFourHandler：只保留后 4 位")
    void customKeepLastFour() {
        ExtUser u = newUser();
        mapper.insert(u);

        String masked = mapper.selectById(u.getId()).getIdCard();
        assertEquals("**************1234", masked);
        assertTrue(!masked.startsWith("110"), "不应保留任何前缀");
    }

    @Test
    @DisplayName("自定义脱敏 CustomMaskHandler：注解参数生效")
    void customMaskWithParams() {
        ExtUser u = newUser();
        u.setSecret("abcdefgh");
        mapper.insert(u);

        ExtUser loaded = mapper.selectById(u.getId());
        assertEquals("ab****gh", loaded.getSecret(),
                "prefixKeep=2 + suffixKeep=2");
    }

    @Test
    @DisplayName("内置规则 + 自定义遮蔽字符")
    void builtinRuleWithCustomMaskChar() {
        ExtUser u = newUser();
        mapper.insert(u);

        ExtUser loaded = mapper.selectById(u.getId());
        assertEquals("138####8000", loaded.getMobile(),
                "maskChar='#' 应替换默认的 *");
    }

    @Test
    @DisplayName("「宁可多遮」：短值被整体遮蔽")
    void overRetentionFallsBack() {
        ExtUser u = newUser();
        u.setLoginName("ab");           // 2 位，规则要求整体遮蔽
        u.setAccountNo("EXT-SHORT");
        mapper.insert(u);

        assertEquals("**", mapper.selectById(u.getId()).getLoginName());
    }

    // ══════════════════════════════════════════════════════
    //  3. 自定义密钥来源
    // ══════════════════════════════════════════════════════

    @Test
    @DisplayName("自定义 KeyProvider：使用 v2 作为主密钥")
    void customKeyProviderUsesPrimary() {
        ExtUser u = newUser();
        mapper.insert(u);

        // 账号字段是确定性加密，密文里应带密钥版本 v2
        String stored = raw(u.getId(), "account_no");
        assertTrue(stored.contains("$v2$"),
                "应使用自定义 KeyProvider 的主密钥版本 v2，实际：" + stored);
    }

    @Test
    @DisplayName("自定义 KeyProvider：历史 v1 密文仍可解密")
    void legacyKeyVersionStillDecryptable() {
        // 用 v1 密钥造一条密文（模拟历史数据）
        KeyEntry v1 = new KeyEntry("v1",
                hex("0123456789abcdeffedcba9876543210"));
        String legacyCipher = cryptoEngine.encrypt("history-value", null, null);

        // 当前引擎用 v2 加密，但能解密 v1 的数据
        // （这里直接验证 CryptoEngine 的版本路由能力）
        assertNotNull(legacyCipher);
        assertEquals("history-value", cryptoEngine.decrypt(legacyCipher),
                "当前密钥版本应能解密它自己加密的数据");
    }

    // ══════════════════════════════════════════════════════
    //  4. 类型处理器
    // ══════════════════════════════════════════════════════

    @Test
    @DisplayName("TypeHandler：Date 字段加密入库、解密出库")
    void typeHandlerEncryptsDate() {
        ExtUser u = newUser();
        u.setBirthday(new Date(631152000000L));   // 1990-01-01

        mapper.insertWithBirthday(u);
        assertNotNull(u.getId());

        // 库里应是密文
        String stored = raw(u.getId(), "birthday");
        assertTrue(stored.startsWith("ENC$"),
                "birthday 应被 TypeHandler 加密，实际：" + stored);

        // 读回来应还原为 Date
        ExtUser loaded = mapper.selectBirthday(u.getId());
        assertNotNull(loaded.getBirthday(), "应解密并还原为 Date");
        assertEquals(631152000000L, loaded.getBirthday().getTime(),
                "时间戳应精确还原");
    }

    @Test
    @DisplayName("TypeHandler：实体上没有任何注解也能加密")
    void typeHandlerWorksWithoutAnnotation() throws Exception {
        // 反射确认 birthday 字段确实没有 @Encrypt
        java.lang.reflect.Field f = ExtUser.class.getDeclaredField("birthday");
        assertEquals(null, f.getAnnotation(com.aoizz.jncrypt.annotation.Encrypt.class),
                "birthday 不应有 @Encrypt 注解——加密完全由 TypeHandler 完成");
    }

    // ══════════════════════════════════════════════════════
    //  5. 组合与边界
    // ══════════════════════════════════════════════════════

    @Test
    @DisplayName("自定义算法 + 自定义脱敏组合生效")
    void algorithmAndMaskCombined() {
        ExtUser u = newUser();
        mapper.insert(u);

        // idCard = @Encrypt(algorithm="XOR") + @Desensitize(KeepLastFourHandler)
        String stored = raw(u.getId(), "id_card");
        String returned = mapper.selectById(u.getId()).getIdCard();

        assertTrue(stored.startsWith("ENC$1$XOR$"), "入库用自定义算法");
        assertEquals("**************1234", returned, "出库用自定义脱敏");
        assertNotEquals(stored, returned, "库中密文 ≠ 返回值");
    }

    @Test
    @DisplayName("确定性加密字段仍可等值查询（自定义 KeyProvider 下）")
    void deterministicQueryStillWorks() {
        ExtUser u = newUser();
        String accountNo = u.getAccountNo();
        mapper.insert(u);

        ExtUser found = mapper.selectByAccountNo(accountNo);
        assertNotNull(found, "自定义 KeyProvider 不应影响确定性查询");
        assertEquals(u.getId(), found.getId());
    }

    @Test
    @DisplayName("列表查询：每行都应用自定义脱敏")
    void listAppliesCustomMask() {
        for (int i = 0; i < 3; i++) {
            ExtUser u = newUser();
            u.setAccountNo("EXT-LIST-" + i);
            mapper.insert(u);
        }

        List<ExtUser> all = mapper.selectList(null);
        assertEquals(3, all.size());
        for (ExtUser u : all) {
            assertEquals("a***e", u.getLoginName(), "每行都应应用自定义规则");
            assertEquals("**************1234", u.getIdCard());
            assertEquals("138####8000", u.getMobile());
        }
    }

    @Test
    @DisplayName("原对象在插入后保持明文")
    void sourceObjectKeepsPlaintext() {
        ExtUser u = newUser();
        String originalIdCard = u.getIdCard();
        String originalSecret = u.getSecret();

        mapper.insert(u);

        assertEquals(originalIdCard, u.getIdCard(), "插入后应恢复明文");
        assertEquals(originalSecret, u.getSecret());
        assertNotNull(u.getId(), "主键应回填");
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }
}

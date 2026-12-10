package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.sample.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 边界与异常场景测试。
 *
 * <p>这一组回答使用方最常问的问题：空值怎么办？中文和 emoji 会不会坏？
 * 密文被改坏了怎么办？列宽不够会怎样？</p>
 */
@DisplayName("边界场景")
class EdgeCaseTest extends BaseIntegrationTest {

    @Test
    @DisplayName("空值与空串：原样处理，不加密不报错")
    void nullAndEmptyValues() {
        User u = newUser();
        u.setIdCard(null);
        u.setEmail("");
        u.setRemark(null);

        userMapper.insert(u);
        assertNotNull(u.getId(), "空字段不应阻止插入");

        User loaded = userMapper.selectById(u.getId());
        assertNull(loaded.getIdCard(), "null 进去 null 出来");
        assertEquals("", loaded.getEmail(), "空串进去空串出来");

        // 注意：id_card / email / account_no 在表里是 NOT NULL DEFAULT ''，
        // 若插入 null 会被 MySQL 转成空串。需要区分 null 与空串时，
        // 建表应允许 NULL。这里验证的是「空值不会导致加解密失败」。
    }

    @Test
    @DisplayName("中文与 emoji 正确往返")
    void unicodeRoundTrip() {
        User u = newUser("欧阳锋😀", "13200000001", "110101199009099012");
        u.setRemark("中文备注：包含标点，符号！@#¥%…&*（）【】");
        userMapper.insert(u);

        // 密文必须是纯 ASCII（base64），不受数据库字符集影响
        String stored = rawRemark(u.getId());
        assertTrue(stored.matches("[\\x20-\\x7E]+"),
                "密文应全为可打印 ASCII，实际：" + stored);

        User loaded = userMapper.selectById(u.getId());
        assertEquals("中文备注：包含标点，符号！@#¥%…&*（）【】", loaded.getRemark(),
                "复杂中文应完整往返");
        assertTrue(loaded.getName().contains("*"), "含 emoji 的姓名应正常脱敏");
    }

    @Test
    @DisplayName("超长文本跨块加解密")
    void longTextCrossBlocks() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            sb.append("数据安全组件");
        }
        // 600 字符，远超一个 SM4 分组（16 字节），又不超过 remark 的 VARCHAR(1024)。
        // 密文膨胀约 4 倍，所以建表时 TEXT 或 VARCHAR(4096) 更稳妥。
        String longText = sb.toString();

        User u = newUser();
        u.setRemark(longText);
        userMapper.insert(u);

        User loaded = userMapper.selectById(u.getId());
        assertEquals(longText, loaded.getRemark(), "长文本应完整往返");
        assertIsCipher(rawRemark(u.getId()), "长文本备注");
    }

    @Test
    @DisplayName("密文被改坏时返回 null，而不是把密文暴露给业务层")
    void corruptedCipherIsNotExposed() {
        User u = newUser();
        userMapper.insert(u);

        // 模拟数据损坏或密钥不匹配：把密文改坏
        StringBuilder broken = new StringBuilder("ENC$1$SM4CBC$v1$");
        for (int i = 0; i < 88; i++) {
            broken.append('A');
        }
        jdbc.update("UPDATE t_user SET id_card = ? WHERE id = ?",
                broken.toString(), u.getId());

        User loaded = userMapper.selectById(u.getId());

        assertNotNull(loaded, "查询本身不应崩溃");
        assertNull(loaded.getIdCard(),
                "解密失败必须置 null。若返回原密文，脱敏规则会把它当明文再处理一次，"
                        + "业务拿到一个既不是明文也不是完整密文的四不像值，极难排查");

        // 其它字段不受影响
        assertEquals("138****8000", loaded.getMobile());
    }

    @Test
    @DisplayName("批量插入：每个元素都加密并恢复明文")
    void batchInsert() {
        List<User> users = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            User u = newUser("批量" + i, "139000000" + (10 + i), "1101011990010100" + String.format("%02d", i));
            users.add(u);
        }

        for (User u : users) {
            userMapper.insert(u);
        }

        assertEquals(20, rowCount());

        for (User u : users) {
            assertNotNull(u.getId(), "每个元素的主键都应回填");
            assertTrue(u.getIdCard().startsWith("110101"),
                    "插入后每个原对象都应恢复明文，实际：" + u.getIdCard());
            assertIsCipher(rawIdCard(u.getId()), "批量第 " + u.getId() + " 行");
        }
    }

    @Test
    @DisplayName("历史明文数据：能正常读出，不会被误当密文解密")
    void legacyPlaintextData() {
        // 模拟上线前就存在的明文记录（直接写库，绕过拦截器）
        jdbc.update("INSERT INTO t_user(name, mobile, id_card, email, account_no, remark) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                "历史用户", "13700000001", "110101198001019999",
                "legacy@example.com", "LEGACY-001", "历史备注");

        Long id = jdbc.queryForObject(
                "SELECT id FROM t_user WHERE account_no = 'LEGACY-001'", Long.class);

        User loaded = userMapper.selectById(id);

        assertNotNull(loaded, "历史明文记录应能正常读出");
        assertEquals("110***********9999", loaded.getIdCard(),
                "明文身份证应原样保留后脱敏，而不是被尝试解密");
        assertEquals("历史备注", loaded.getRemark(), "明文备注原样返回");
    }

    @Test
    @DisplayName("密文膨胀实测：为建表列宽提供依据")
    void cipherExpansionMeasurement() {
        User u = newUser();
        String plain = u.getIdCard();       // 18 字符
        userMapper.insert(u);

        String cipher = rawIdCard(u.getId());
        double ratio = cipher.length() / (double) plain.length();

        System.out.println("  ┌─────────────────────────────────────────────┐");
        System.out.println("  │ 密文膨胀实测                                │");
        System.out.println("  ├─────────────────────────────────────────────┤");
        System.out.println("  │ 明文长度 : " + plain.length() + " 字符");
        System.out.println("  │ 密文长度 : " + cipher.length() + " 字符");
        System.out.println("  │ 膨胀倍数 : " + String.format("%.2f", ratio) + "x");
        System.out.println("  │ 建议列宽 : VARCHAR(" + (int) Math.ceil(cipher.length() * 1.5) + ") 以上");
        System.out.println("  └─────────────────────────────────────────────┘");

        assertTrue(ratio > 3.0,
                "密文膨胀约 4 倍，建表时列宽必须按此预留。"
                        + "若按明文长度建 VARCHAR(18)，插入会报 Data too long");
    }
}

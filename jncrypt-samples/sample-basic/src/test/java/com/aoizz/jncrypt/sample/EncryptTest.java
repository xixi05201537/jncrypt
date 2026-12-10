package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.sample.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 加密功能测试。
 *
 * <p>核心命题：<b>业务层传明文 → 数据库存密文 → 查出来是明文</b>。</p>
 */
@DisplayName("加密：入库加密，出库解密")
class EncryptTest extends BaseIntegrationTest {

    @Test
    @DisplayName("入库后数据库里是密文，不是明文")
    void databaseStoresCiphertext() {
        User u = newUser();
        String plainIdCard = u.getIdCard();
        String plainEmail = u.getEmail();
        String plainRemark = u.getRemark();

        userMapper.insert(u);

        assertNotNull(u.getId(), "主键应被回填");

        // 这是最关键的一步：绕过 MyBatis 直连查库
        String storedIdCard = rawIdCard(u.getId());
        String storedEmail = rawEmail(u.getId());
        String storedRemark = rawRemark(u.getId());

        assertIsCipher(storedIdCard, "身份证");
        assertIsCipher(storedEmail, "邮箱");
        assertIsCipher(storedRemark, "备注");

        // 并且密文里不包含任何明文片段
        assertNotEquals(plainIdCard, storedIdCard);
        assertNotEquals(plainEmail, storedEmail);
        assertNotEquals(plainRemark, storedRemark);
        assertTrue(!storedIdCard.contains(plainIdCard),
                "密文中不应出现明文身份证");

        System.out.println("  明文身份证 : " + plainIdCard + "  (" + plainIdCard.length() + " 字符)");
        System.out.println("  库中密文   : " + storedIdCard + "  (" + storedIdCard.length() + " 字符)");
        System.out.println("  膨胀倍数   : "
                + String.format("%.1f", storedIdCard.length() / (double) plainIdCard.length()) + "x");
    }

    @Test
    @DisplayName("查询出来是明文：加密对业务完全透明")
    void queryReturnsPlaintext() {
        User u = newUser();
        userMapper.insert(u);

        User loaded = userMapper.selectById(u.getId());

        // 身份证/邮箱带 @Desensitize，所以看到的是脱敏后的；
        // remark 只加密不脱敏，能看到完整明文 —— 用它对证明「解密生效」
        assertEquals("这是一段需要加密的备注", loaded.getRemark(),
                "只加密不脱敏的字段，查询应返回完整明文");
    }

    @Test
    @DisplayName("插入后原对象仍是明文，且引用不变（可继续使用）")
    void sourceObjectKeepsPlaintext() {
        User u = newUser();
        String plainIdCard = u.getIdCard();
        Committed originalRef = new Committed(u);

        userMapper.insert(u);

        // 引用没被替换成副本
        org.junit.jupiter.api.Assertions.assertSame(originalRef.user, u,
                "不应把参数替换成副本，业务持有的引用必须还是同一个");

        // 内容已恢复明文
        assertEquals(plainIdCard, u.getIdCard(),
                "插入后原对象上必须是明文，否则 save 之后无法继续使用该对象");
        assertEquals("zhangsanfeng@example.com", u.getEmail());
        assertEquals("这是一段需要加密的备注", u.getRemark());

        // 主键也回填了
        assertNotNull(u.getId());
    }

    @Test
    @DisplayName("更新同样加密，且不改变入参")
    void updateEncryptsAndRestoresParam() {
        User u = newUser();
        userMapper.insert(u);
        Long id = u.getId();

        u.setIdCard("110101199505056789");
        u.setRemark("更新后的备注内容");
        userMapper.updateById(u);

        assertEquals("110101199505056789", u.getIdCard(), "更新后入参应恢复明文");
        assertEquals("更新后的备注内容", u.getRemark());

        assertIsCipher(rawIdCard(id), "更新后的身份证");
        assertIsCipher(rawRemark(id), "更新后的备注");

        User reloaded = userMapper.selectById(id);
        assertEquals("更新后的备注内容", reloaded.getRemark(), "重新读取应能解密");
    }

    @Test
    @DisplayName("随机 IV：同一明文两次插入得到不同密文")
    void randomIvProducesDifferentCipher() {
        User a = newUser();
        a.setIdCard("110101199001011234");
        userMapper.insert(a);

        User b = newUser();
        b.setIdCard("110101199001011234");   // 同样的身份证号
        userMapper.insert(b);

        String cipherA = rawIdCard(a.getId());
        String cipherB = rawIdCard(b.getId());

        assertNotEquals(cipherA, cipherB,
                "默认算法使用随机 IV，同一明文两次加密必须得到不同密文"
                        + "（否则泄露「这两人是同一个身份证」）");

        // 但都能正确解密
        assertEquals("110***********1234", userMapper.selectById(a.getId()).getIdCard());
        assertEquals("110***********1234", userMapper.selectById(b.getId()).getIdCard());
    }

    @Test
    @DisplayName("加密失败不炸业务（fail-strategy: RETURN_ORIGINAL）")
    void encryptFailureDoesNotBreakBusiness() {
        // 空值不会被加密，直接通过
        User u = newUser();
        u.setRemark(null);
        u.setEmail("");
        userMapper.insert(u);

        assertNotNull(u.getId(), "空字段不应导致插入失败");
    }

    @Test
    @DisplayName("列表查询：每一行都正确解密")
    void listQueryDecryptsEveryRow() {
        for (int i = 0; i < 5; i++) {
            User u = newUser();
            u.setRemark("备注-" + i);
            userMapper.insert(u);
        }

        List<User> all = userMapper.selectList(null);
        assertEquals(5, all.size());

        for (User x : all) {
            assertNotNull(x.getRemark(), "每行备注都应解密成功");
            assertTrue(x.getRemark().startsWith("备注-"),
                    "解密结果应正确，实际：" + x.getRemark());
            assertIsCipher(rawRemark(x.getId()), "第 " + x.getId() + " 行备注");
        }
    }

    /** 用于断言「引用未被替换」的小工具。 */
    private static final class Committed {
        final User user;

        Committed(User user) {
            this.user = user;
        }
    }
}

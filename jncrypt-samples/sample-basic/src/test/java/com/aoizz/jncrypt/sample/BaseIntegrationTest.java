package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.sample.entity.User;
import com.aoizz.jncrypt.sample.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 集成测试基类。
 *
 * <p>提供三样东西：</p>
 * <ol>
 *   <li>{@link UserMapper}：走 MyBatis，会自动加解密/脱敏；</li>
 *   <li>{@link JdbcTemplate}：<b>绕过 MyBatis</b> 直连数据库，
 *       用来证明「库里真的是密文」——这是整套测试最关键的手段；</li>
 *   <li>{@code newUser()} 等构造器：造测试数据。</li>
 * </ol>
 *
 * <p>注意 {@link #raw} 系列方法读取的是数据库中的真实值，
 * 不经过任何拦截器，是判断加密是否真的生效的唯一可信来源。</p>
 */
@SpringBootTest
abstract class BaseIntegrationTest {

    @Autowired
    protected UserMapper userMapper;

    @Autowired
    protected JdbcTemplate jdbc;

    /** 保证每次测试的账号唯一，避免唯一索引冲突。 */
    private static final AtomicLong SEQ = new AtomicLong(System.currentTimeMillis() % 100000);

    @BeforeEach
    void cleanTable() {
        jdbc.execute("DELETE FROM t_user");
    }

    // ─────────────────────────────────────────────
    //  数据构造
    // ─────────────────────────────────────────────

    /** 造一个标准测试用户（全部字段齐全）。 */
    protected User newUser() {
        return newUser("张三丰", "13812348000", "110101199001011234");
    }

    protected User newUser(String name, String mobile, String idCard) {
        long n = SEQ.incrementAndGet();
        User u = new User();
        u.setName(name);
        u.setMobile(mobile);
        u.setIdCard(idCard);
        u.setEmail("zhangsanfeng@example.com");
        u.setAccountNo("ACC-" + n);
        u.setRemark("这是一段需要加密的备注");
        u.setAge(30);
        return u;
    }

    // ─────────────────────────────────────────────
    //  直连数据库读取原始值（绕过所有拦截器）
    // ─────────────────────────────────────────────

    /** 读取某个字段在数据库中的真实存储值。 */
    protected String raw(Long id, String column) {
        return jdbc.queryForObject(
                "SELECT " + column + " FROM t_user WHERE id = ?", String.class, id);
    }

    protected String rawIdCard(Long id) {
        return raw(id, "id_card");
    }

    protected String rawEmail(Long id) {
        return raw(id, "email");
    }

    protected String rawMobile(Long id) {
        return raw(id, "mobile");
    }

    protected String rawAccountNo(Long id) {
        return raw(id, "account_no");
    }

    protected String rawRemark(Long id) {
        return raw(id, "remark");
    }

    protected Integer rowCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM t_user", Integer.class);
    }

    // ─────────────────────────────────────────────
    //  断言辅助
    // ─────────────────────────────────────────────

    /** 断言该值是本组件产出的密文。 */
    protected static void assertIsCipher(String value, String what) {
        org.junit.jupiter.api.Assertions.assertNotNull(value, what + " 不应为 null");
        org.junit.jupiter.api.Assertions.assertTrue(
                value.startsWith("ENC$"),
                what + " 应为密文（ENC$ 开头），实际：" + value);
    }

    /** 断言该值不是密文（即明文）。 */
    protected static void assertIsPlain(String value, String what) {
        org.junit.jupiter.api.Assertions.assertFalse(
                value != null && value.startsWith("ENC$"),
                what + " 不应加密，实际：" + value);
    }
}

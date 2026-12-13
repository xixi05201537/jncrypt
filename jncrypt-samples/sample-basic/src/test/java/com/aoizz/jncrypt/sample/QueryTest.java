package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.sample.entity.User;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 查询能力测试。
 *
 * <p>这一组测试划清「加密后还能怎么查」的边界，是使用方最需要看的部分。</p>
 *
 * <pre>
 * 能查：
 *   ✅ 明文脱敏字段的任意条件（等值 / like）
 *   ✅ 确定性加密字段的等值查询与唯一索引
 *   ✅ 主键查询
 * 不能查：
 *   ❌ 随机加密字段的任何条件（每次密文不同）
 *   ❌ 加密字段的范围 / 排序 / 模糊查询
 * </pre>
 */
@DisplayName("查询：加密后还能怎么查")
class QueryTest extends BaseIntegrationTest {

    @Test
    void nestedConditionsRestoreWrapperForReuse() {
        User first = newUser();
        User second = newUser();
        userMapper.insert(first);
        userMapper.insert(second);
        QueryWrapper<User> wrapper = new QueryWrapper<User>().eq("age", 30)
                .and(group -> group.eq("account_no", first.getAccountNo()).or()
                        .in("account_no", second.getAccountNo(), "not-present"))
                .orderByAsc("id");
        for (int attempt = 0; attempt < 2; attempt++) {
            List<User> found = userMapper.selectList(wrapper);
            assertEquals(2, found.size());
            assertEquals(first.getAccountNo(), found.get(0).getAccountNo());
            assertEquals(second.getAccountNo(), found.get(1).getAccountNo());
            assertTrue(wrapper.getParamNameValuePairs().containsValue(first.getAccountNo()));
            assertTrue(wrapper.getParamNameValuePairs().containsValue(second.getAccountNo()));
        }
    }

    @Test
    void qualifiedInAndOrdinaryFields() {
        User user = newUser();
        userMapper.insert(user);
        QueryWrapper<User> wrapper = new QueryWrapper<User>().in("t_user.account_no", user.getAccountNo())
                .eq("mobile", user.getMobile()).ne("account_no", "");
        assertEquals(user.getId(), userMapper.selectOne(wrapper).getId());
        assertTrue(wrapper.getParamNameValuePairs().containsValue(user.getMobile()));
    }

    @Test
    @DisplayName("确定性加密：可用明文做等值查询")
    void deterministicEqualityQuery() {
        User u = newUser();
        String accountNo = u.getAccountNo();
        userMapper.insert(u);

        // 传明文账号，拦截器会把它加密成确定性密文后比对
        User found = userMapper.selectByAccountNo(accountNo);

        assertNotNull(found, "确定性加密字段应能用明文等值查询");
        assertEquals(u.getId(), found.getId());
        assertEquals(accountNo, found.getAccountNo(), "查回的账号应已解密");
    }

    @Test
    @DisplayName("确定性加密：同一明文恒得同一密文（唯一索引的前提）")
    void deterministicCipherIsStable() {
        // account_no 上有唯一索引，两条同值记录无法同时存在。
        // 因此这里用一个<b>不带唯一索引</b>的确定性字段来验证：
        // 插入两条相同 idCard 的记录，比较其在库中的密文。
        //
        // 注意：User.idCard 是随机加密，所以这个测试改为直接对比
        // 两次独立插入同一个 accountNo 会触发唯一约束——这本身就是
        // 「同明文同密文」在数据库层面的证明，见下一个测试。
        User a = newUser();
        a.setAccountNo("STABLE-CHECK");
        userMapper.insert(a);

        String cipher = rawAccountNo(a.getId());

        // 同一个明文再算一次密文，必须完全相同
        // （通过再次插入相同值被唯一索引拦截来间接证明）
        User b = newUser();
        b.setAccountNo("STABLE-CHECK");
        assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> userMapper.insert(b),
                "同一明文必须产出相同密文，因此会被唯一索引判定为重复——"
                        + "这同时证明了确定性加密的稳定性");

        // 原记录密文未被改变
        assertEquals(cipher, rawAccountNo(a.getId()));
    }

    @Test
    @DisplayName("确定性加密支持唯一索引：重复账号插入失败")
    void uniqueIndexOnDeterministicField() {
        User a = newUser();
        a.setAccountNo("UNIQUE-ACC");
        userMapper.insert(a);

        User b = newUser();
        b.setAccountNo("UNIQUE-ACC");

        assertThrows(DuplicateKeyException.class,
                () -> userMapper.insert(b),
                "确定性加密让唯一索引在密文列上也能正常工作");
    }

    @Test
    @DisplayName("随机加密字段无法用条件查询（这是设计取舍）")
    void randomEncryptedFieldIsNotQueryable() {
        User u = newUser();
        userMapper.insert(u);

        // id_card 用随机 IV，库里每次密文都不同，
        // 拿明文去 where 永远不可能命中
        List<User> found = userMapper.selectList(
                new QueryWrapper<User>().eq("id_card", u.getIdCard()));

        assertEquals(0, found.size(),
                "随机加密字段不支持条件查询——这是为了不泄露相等性而付出的代价。"
                        + "需要按它查的字段应改用 @Encrypt(query = EQUAL)");
    }

    @Test
    @DisplayName("脱敏字段可以正常条件查询")
    void maskedFieldIsQueryable() {
        User u = newUser("张三丰", "13812348000", "110101199001011234");
        userMapper.insert(u);

        // mobile 只脱敏不加密，库里是明文，任何条件都能用
        List<User> found = userMapper.selectList(
                new QueryWrapper<User>().eq("mobile", "13812348000"));
        assertEquals(1, found.size());

        List<User> byLike = userMapper.selectByNameLike("张");
        assertEquals(1, byLike.size());
    }

    @Test
    @DisplayName("QueryWrapper eq 等值查询（确定性字段）")
    void queryWrapperEquality() {
        User u = newUser();
        String accountNo = u.getAccountNo();
        userMapper.insert(u);

        List<User> found = userMapper.selectList(
                new QueryWrapper<User>().eq("account_no", accountNo));

        assertEquals(1, found.size(),
                "QueryWrapper 生成的 MPGENVAL 参数也应被正确加密");
    }

    @Test
    @DisplayName("LambdaQueryWrapper 等值查询")
    void lambdaQueryWrapperEquality() {
        User u = newUser();
        String accountNo = u.getAccountNo();
        userMapper.insert(u);

        List<User> found = userMapper.selectList(
                new LambdaQueryWrapper<User>().eq(User::getAccountNo, accountNo));

        assertEquals(1, found.size(), "LambdaQueryWrapper 应正常工作");
    }

    @Test
    @DisplayName("Wrapper in 查询（多个参数键）")
    void wrapperIn() {
        User a = newUser();
        a.setAccountNo("IN-1");
        userMapper.insert(a);

        User b = newUser();
        b.setAccountNo("IN-2");
        userMapper.insert(b);

        List<User> found = userMapper.selectList(
                new QueryWrapper<User>().in("account_no", Arrays.asList("IN-1", "IN-2", "IN-3")));

        assertEquals(2, found.size(), "in 查询应命中两条");
    }

    @Test
    @DisplayName("按实体条件查询（new QueryWrapper<>(entity)）")
    void entityConditionWrapper() {
        User u = newUser();
        u.setAccountNo("ENT-1");
        userMapper.insert(u);

        User probe = new User();
        probe.setAccountNo("ENT-1");

        List<User> found = userMapper.selectList(new QueryWrapper<User>(probe));
        assertTrue(found.size() >= 1, "按实体条件查询应命中");
    }

    @Test
    @DisplayName("同会话重复查询结果一致（一级缓存未被污染）")
    void repeatedQueryIsConsistent() {
        User u = newUser();
        userMapper.insert(u);

        User first = userMapper.selectById(u.getId());
        User second = userMapper.selectById(u.getId());

        assertEquals(first.getMobile(), second.getMobile(),
                "二次查询必须仍返回脱敏值，不能拿到缓存里未脱敏的原对象");
        assertEquals(first.getIdCard(), second.getIdCard());
        assertEquals("138****8000", second.getMobile());
    }
}

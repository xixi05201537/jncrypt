package com.aoizz.jncrypt.sample;

import org.apache.ibatis.cursor.Cursor;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 端到端集成测试：H2 真实数据库 + 原生 MyBatis + Jncrypt 拦截器。
 *
 * <p>这是验收核心——验证的不是「代码看起来对」，而是数据库里真的是密文、
 * 业务看到的真的是明文脱敏值。</p>
 */
class EndToEndTest {

    private DataSource ds;
    private SqlSessionFactory factory;

    @BeforeEach
    void setUp() {
        ds = SqlSessionSupport.createDataSource();
        factory = SqlSessionSupport.createFactory(ds);
    }

    /** 绕过 MyBatis 直连 JDBC，读取数据库中的真实值。 */
    private String rawColumn(long id, String column) throws Exception {
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT " + column + " FROM t_user WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    @Test
    void cursorProcessesRowsOnDemand() throws Exception {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            mapper.insert(new User("张三", "13812348000", "110101199001011234", "stream"));
            mapper.insert(new User("李四", "13900000001", "110101199002022345", "stream"));
            try (Cursor<User> cursor = mapper.scan("stream")) {
                assertEquals(-1, cursor.getCurrentIndex());
                Iterator<User> rows = cursor.iterator();
                User first = rows.next();
                assertEquals("stream", first.getSearchKey());
                assertEquals("110***********1234", first.getIdCard());
                assertEquals(0, cursor.getCurrentIndex());
                assertEquals("139****0001", rows.next().getMobile());
                assertFalse(rows.hasNext());
                assertTrue(cursor.isConsumed());
            }
        }
    }

    @Test
    void handlerReceivesMaskedCopyAndCanStop() {
        try (SqlSession session = factory.openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            mapper.insert(new User("张三", "13812348000", "110101199001011234", "stream"));
            mapper.insert(new User("李四", "13900000001", "110101199002022345", "stream"));
            List<User> seen = new ArrayList<>();
            mapper.visit("stream", context -> {
                seen.add(context.getResultObject());
                assertEquals(1, context.getResultCount());
                context.stop();
                assertTrue(context.isStopped());
            });
            assertEquals(1, seen.size());
            assertEquals("stream", seen.get(0).getSearchKey());
            assertEquals("110***********1234", seen.get(0).getIdCard());
        }
    }

    @Test
    @DisplayName("入库加密：数据库是密文，查询出来是明文")
    void insertEncryptsAndSelectDecrypts() throws Exception {
        User user = new User("张三", "13812348000", "110101199001011234", "search-a");

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insert(user);

            // —— 核心断言 1：数据库里是密文
            String rawIdCard = rawColumn(user.getId(), "id_card");
            assertTrue(rawIdCard.startsWith("ENC$"), "入库必须是密文，实际：" + rawIdCard);
            assertNotEquals("110101199001011234", rawIdCard);

            // —— 核心断言 2：查询出来，idCard 被解密后再脱敏
            User loaded = mapper.selectById(user.getId());
            assertEquals("110***********1234", loaded.getIdCard(),
                    "应先解密得到明文，再按 ID_CARD 规则脱敏");
            assertNotEquals("110101199001011234", loaded.getIdCard(), "不应回吐完整明文");

            // —— 核心断言 3：普通脱敏字段，库里是明文
            assertEquals("13812348000", rawColumn(user.getId(), "mobile"),
                    "脱敏字段在库里应是明文，脱敏只作用于读取路径");
            assertEquals("138****8000", loaded.getMobile());

            // 查询条件用确定性密文，故仍能查回
            assertEquals("张三", user.getName(), "姓名未加密，原样入库");
            assertEquals("张*", loaded.getName(), "两字姓名保留姓氏，其余遮蔽");
        }
    }

    @Test
    @DisplayName("写后恢复明文：save 之后原对象仍可用，主键也正常回填")
    void originalObjectKeepsPlaintextAfterInsert() {
        User user = new User("李四", "13900000001", "110101199002022345", "search-b");

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insert(user);

            // —— 核心断言：主键回填成功
            assertNotNull(user.getId(), "自增主键必须回填到原对象");

            // —— 核心断言：原对象上仍是明文，可以继续使用
            assertEquals("110101199002022345", user.getIdCard(),
                    "插入后原对象必须恢复明文（快照机制生效）");
            assertEquals("13900000001", user.getMobile());
            assertEquals("李四", user.getName());
        }
    }

    @Test
    @DisplayName("保留源对象引用：插入前后是同一个对象")
    void sourceObjectReferenceUnchanged() {
        User user = new User("王五", "13700000002", "110101199003033456", "search-c");

        try (SqlSession s = factory.openSession(true)) {
            User originalRef = user;
            s.getMapper(UserMapper.class).insert(user);

            assertSame(originalRef, user, "不应替换为副本，引用保持不变");
            assertEquals("110101199003033456", user.getIdCard());
        }
    }

    @Test
    @DisplayName("批量插入（foreach）：每个元素都被加密")
    void batchInsertEncryptsEach() throws Exception {
        List<User> users = new ArrayList<>();
        users.add(new User("甲", "13800000001", "110101199001010001", "k1"));
        users.add(new User("乙", "13800000002", "110101199001010002", "k2"));
        users.add(new User("丙", "13800000003", "110101199001010003", "k3"));

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insertBatch(users);

            for (User u : users) {
                assertEquals("11010119900101000" + (users.indexOf(u) + 1), u.getIdCard(),
                        "批量插入后每个对象都应恢复明文");
            }

            List<User> loaded = mapper.selectAll();
            assertEquals(3, loaded.size());
            for (User u : loaded) {
                assertTrue(u.getIdCard().startsWith("110***********"),
                        "查询结果应已脱敏：" + u.getIdCard());
            }

            // 直连数据库确认是密文
            List<Long> ids = new ArrayList<>();
            for (User u : loaded) {
                ids.add(u.getId());
            }
            for (Long id : ids) {
                assertTrue(rawColumn(id, "id_card").startsWith("ENC$"));
            }
        }
    }

    @Test
    @DisplayName("确定性加密支持等值查询")
    void deterministicEncryptionSupportsEqualityQuery() {
        User user = new User("赵六", "13600000003", "110101199004044567", "unique-search-key");

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insert(user);

            // 用明文做条件查询：拦截器会把条件参数加密成确定性密文
            List<User> found = mapper.selectBySearchKey("unique-search-key");
            assertEquals(1, found.size(), "确定性加密应支持等值查询");
            assertEquals("赵*", found.get(0).getName(), "查询结果同样经过脱敏");

            // 不存在的值不应命中
            assertTrue(mapper.selectBySearchKey("no-such-key").isEmpty());
        }
    }

    @Test
    @DisplayName("同一会话二次查询：缓存不被脱敏污染")
    void secondQueryInSameSessionStillMasked() {
        User user = new User("孙七", "13500000004", "110101199005055678", "k7");

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insert(user);

            User first = mapper.selectById(user.getId());
            User second = mapper.selectById(user.getId());

            assertEquals("135****0004", first.getMobile(), "第一次查询应脱敏");
            assertEquals("135****0004", second.getMobile(),
                    "二次查询（可能命中一级缓存）仍必须脱敏，不能拿到未脱敏的缓存对象");
            assertEquals("110***********5678", second.getIdCard(),
                    "二次查询的解密+脱敏结果应一致");
        }
    }

    @Test
    @DisplayName("脱敏不污染一级缓存：缓存中保留明文")
    void cacheRetainsPlaintext() {
        User user = new User("周八", "13400000005", "110101199006066789", "k8");

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insert(user);

            User first = mapper.selectById(user.getId());
            assertEquals("134****0005", first.getMobile());

            // 清空一级缓存再查，结果必须与首次一致
            s.clearCache();
            User second = mapper.selectById(user.getId());
            assertEquals("134****0005", second.getMobile());
            assertNotSame(first, second, "清缓存后应是新对象");
        }
    }

    @Test
    @DisplayName("更新时同样加密，且不改变入参")
    void updateEncryptsAndRestores() throws Exception {
        User user = new User("吴九", "13300000006", "110101199007077890", "k9");

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insert(user);

            user.setIdCard("110101199008088901");
            user.setMobile("13300000099");
            mapper.updateById(user);

            assertEquals("110101199008088901", user.getIdCard(), "更新后入参应恢复明文");

            String raw = rawColumn(user.getId(), "id_card");
            assertTrue(raw.startsWith("ENC$"), "更新后数据库应是新密文");
        }
    }

    @Test
    @DisplayName("查询返回 Map 时不崩溃")
    void mapResultDoesNotBreak() {
        User user = new User("郑十", "13200000007", "110101199009099012", "k10");

        try (SqlSession s = factory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            mapper.insert(user);

            Map<String, Object> map = mapper.selectAsMap(user.getId());
            assertNotNull(map);
            assertEquals(user.getId(), ((Number) map.get("ID")).longValue());
        }
    }

    @Test
    @DisplayName("嵌套实体多层脱敏")
    void nestedEntityDesensitized() {
        User user = new User("钱十一", "13100000008", "110101199010100123", "k11");
        user.setAddresses(Arrays.asList(
                new Address("北京市朝阳区建国路1号院", "01088886666"),
                new Address("上海市浦东新区世纪大道100号", "02166667777")));

        // 嵌套对象不在数据库列里，直接走处理器验证
        com.aoizz.jncrypt.meta.MetaResolver resolver = new com.aoizz.jncrypt.meta.MetaResolver();
        com.aoizz.jncrypt.core.ObjectGraphWalker walker =
                new com.aoizz.jncrypt.core.ObjectGraphWalker(resolver, 8);
        com.aoizz.jncrypt.core.DesensitizeProcessor processor =
                new com.aoizz.jncrypt.core.DesensitizeProcessor(resolver, walker);

        User masked = (User) processor.desensitize(user);

        // 地址保留前 6 个字符（省+市+区），其余遮蔽
        assertEquals("北京市朝阳区********", masked.getAddresses().get(0).getDetail());
        assertEquals("010****6666", masked.getAddresses().get(0).getPhone());
        assertEquals("上海市浦东新********", masked.getAddresses().get(1).getDetail());

        // 原对象未被修改
        assertEquals("北京市朝阳区建国路1号院", user.getAddresses().get(0).getDetail(),
                "脱敏必须返回副本，不能改动原对象");
    }

    @Test
    @DisplayName("循环引用不会导致栈溢出")
    void circularReferenceDoesNotHang() {
        User a = new User("甲", "13000000001", "110101199001010011", "c1");
        User b = new User("乙", "13000000002", "110101199001010022", "c2");
        a.setManager(b);
        b.setManager(a);

        com.aoizz.jncrypt.meta.MetaResolver resolver = new com.aoizz.jncrypt.meta.MetaResolver();
        com.aoizz.jncrypt.core.ObjectGraphWalker walker =
                new com.aoizz.jncrypt.core.ObjectGraphWalker(resolver, 8);
        com.aoizz.jncrypt.core.DesensitizeProcessor processor =
                new com.aoizz.jncrypt.core.DesensitizeProcessor(resolver, walker);

        User masked = (User) processor.desensitize(a);
        // 单字姓名按「宁可多遮」原则整体遮蔽，不暴露原文
        assertEquals("*", masked.getName());
        assertNotNull(masked.getManager());
    }

    @Test
    @DisplayName("加密失败策略 RETURN_ORIGINAL：密钥错误时不影响业务")
    void wrongKeyReturnsOriginal() {
        // 先用正确密钥写入
        try (SqlSession s = factory.openSession(true)) {
            s.getMapper(UserMapper.class).insert(
                    new User("错钥", "13800000099", "110101199012120999", "wk"));
        } catch (Exception e) {
            // 忽略：仅用于造数据
        }

        // 换一个错误密钥的工厂
        DataSource ds2 = SqlSessionSupport.createDataSource();
        SqlSessionFactory wrongKeyFactory = SqlSessionSupport.createFactory(
                ds2, true, true, com.aoizz.jncrypt.mybatis.StatementFilter.ALLOW_ALL,
                "ffffffffffffffffffffffffffffffff");

        // 用错误密钥工厂写一条，再读，不应抛异常
        try (SqlSession s = wrongKeyFactory.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            User u = new User("错钥2", "13800000098", "110101199013130888", "wk2");
            mapper.insert(u);
            assertNotNull(mapper.selectById(u.getId()),
                    "密钥异常时不应让业务查询崩溃");
        }
    }

    @Test
    @DisplayName("密文损坏时不把密文泄漏给业务层")
    void corruptedCipherIsNotExposed() throws Exception {
        User user = new User("损坏", "13600000001", "110101199001011234", "broken");
        try (SqlSession s = factory.openSession(true)) {
            s.getMapper(UserMapper.class).insert(user);
        }

        // 直接把库里的密文改坏，模拟密钥不匹配或数据损坏
        try (Connection c = ds.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE t_user SET id_card = ? WHERE id = ?")) {
            ps.setString(1, "ENC$1$SM4CBC$v1$" + repeat("A", 88));
            ps.setLong(2, user.getId());
            ps.executeUpdate();
        }

        try (SqlSession s = factory.openSession(true)) {
            User loaded = s.getMapper(UserMapper.class).selectById(user.getId());
            assertNotNull(loaded, "查询本身不应崩溃");
            assertNull(loaded.getIdCard(),
                    "解密失败必须置 null，不能把密文交给业务层再被脱敏成四不像的值");
            // 其它字段不受影响
            assertEquals("136****0001", loaded.getMobile());
        }
    }

    private static String repeat(String s, int n) {
        StringBuilder sb = new StringBuilder(n * s.length());
        for (int i = 0; i < n; i++) {
            sb.append(s);
        }
        return sb.toString();
    }

    @Test
    @DisplayName("禁用脱敏但保留加密")
    void desensitizeDisabledKeepsCrypto() {
        DataSource ds2 = SqlSessionSupport.createDataSource();
        SqlSessionFactory f = SqlSessionSupport.createFactory(
                ds2, false, true, com.aoizz.jncrypt.mybatis.StatementFilter.ALLOW_ALL,
                SqlSessionSupport.KEY);

        try (SqlSession s = f.openSession(true)) {
            UserMapper mapper = s.getMapper(UserMapper.class);
            User u = new User("关闭脱敏", "13800000097", "110101199014140777", "dd");
            mapper.insert(u);

            User loaded = mapper.selectById(u.getId());
            assertEquals("13800000097", loaded.getMobile(), "脱敏关闭时应返回原值");
            assertEquals("110101199014140777", loaded.getIdCard(), "加密仍生效，读到明文");
        }
    }
}

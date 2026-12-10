package com.aoizz.jncrypt.compat;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.mybatis.JncryptInterceptor;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MyBatis-Plus 兼容性验证（跨版本复用）。
 *
 * <p>重点覆盖 Wrapper 的三种形态，这是「不解析 SQL」架构最大的风险点：</p>
 * <ol>
 *   <li>{@code eq("column", value)}：参数进 {@code paramNameValuePairs}，键为 MPGENVAL1；</li>
 *   <li>{@code new QueryWrapper<>(entity)}：条件由 MP 内部依 entity 动态生成；</li>
 *   <li>{@code in("column", list)}：一次生成多个参数键。</li>
 * </ol>
 */
class MybatisPlusCompatTest {

    static final String KEY = "0123456789abcdeffedcba9876543210";

    /** MP 实体。用静态嵌套类，顺带验证 MetaResolver 支持这种常见写法。 */
    @TableName("t_user")
    public static class MpUser {
        @TableId(type = IdType.AUTO)
        private Long id;

        @com.aoizz.jncrypt.annotation.Desensitize(
                rule = com.aoizz.jncrypt.enums.DesensitizeRule.CHINESE_NAME)
        private String name;

        @com.aoizz.jncrypt.annotation.Desensitize(
                rule = com.aoizz.jncrypt.enums.DesensitizeRule.MOBILE)
        private String mobile;

        @com.aoizz.jncrypt.annotation.Encrypt
        @com.aoizz.jncrypt.annotation.Desensitize(
                rule = com.aoizz.jncrypt.enums.DesensitizeRule.ID_CARD)
        @TableField("id_card")
        private String idCard;

        @com.aoizz.jncrypt.annotation.Encrypt(
                query = com.aoizz.jncrypt.enums.QueryMode.EQUAL)
        @TableField("account_no")
        private String accountNo;

        public MpUser() {
        }

        public MpUser(String name, String mobile, String idCard, String accountNo) {
            this.name = name;
            this.mobile = mobile;
            this.idCard = idCard;
            this.accountNo = accountNo;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public String getMobile() { return mobile; }
        public void setMobile(String mobile) { this.mobile = mobile; }
        public String getIdCard() { return idCard; }
        public void setIdCard(String idCard) { this.idCard = idCard; }
        public String getAccountNo() { return accountNo; }
        public void setAccountNo(String accountNo) { this.accountNo = accountNo; }
    }

    public interface MpUserMapper extends BaseMapper<MpUser> {
        @Select("SELECT id, name, mobile, id_card AS idCard, account_no AS accountNo "
                + "FROM t_user WHERE account_no = #{accountNo}")
        MpUser selectByAccountNo(@Param("accountNo") String accountNo);
    }

    private DataSource ds;
    private SqlSessionFactory factory;

    @BeforeEach
    void setUp() throws Exception {
        UnpooledDataSource dataSource = new UnpooledDataSource(
                "org.h2.Driver",
                "jdbc:h2:mem:mp_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1;MODE=MySQL",
                "sa", "");
        try (Connection c = dataSource.getConnection()) {
            c.createStatement().execute("CREATE TABLE t_user ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "name VARCHAR(64), mobile VARCHAR(64),"
                    + "id_card VARCHAR(256), account_no VARCHAR(256))");
        }

        MetaResolver resolver = new MetaResolver();
        ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
        Map<String, CryptoAlgorithm> algs = new HashMap<String, CryptoAlgorithm>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        CryptoEngine engine = new CryptoEngine(algs,
                new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
                FailStrategy.RETURN_ORIGINAL);

        com.baomidou.mybatisplus.core.MybatisConfiguration cfg =
                new com.baomidou.mybatisplus.core.MybatisConfiguration();
        cfg.setEnvironment(new Environment("mp", new JdbcTransactionFactory(), dataSource));

        com.baomidou.mybatisplus.core.injector.DefaultSqlInjector injector =
                new com.baomidou.mybatisplus.core.injector.DefaultSqlInjector();
        cfg.addMapper(MpUserMapper.class);
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(cfg, "");
        assistant.setCurrentNamespace(MpUserMapper.class.getName());
        // 注册 BaseMapper 的 CRUD 语句
        injector.inspectInject(assistant, MpUserMapper.class);

        cfg.addInterceptor(new JncryptInterceptor(
                new CryptoProcessor(resolver, walker, engine),
                new DesensitizeProcessor(resolver, walker),
                null, true, true));

        this.ds = dataSource;
        this.factory = new com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder()
                .build(cfg);
    }

    @Test
    @DisplayName("MP insert：加密入库 + 主键回填 + 原对象保持明文")
    void mpInsert() throws Exception {
        MpUser u = new MpUser("张三丰", "13812348000", "110101199001011234", "MP-1");
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            assertEquals(1, m.insert(u));

            assertNotNull(u.getId(), "MP 的 useGeneratedKeys 同样必须回填到原对象");
            assertEquals("110101199001011234", u.getIdCard(), "插入后原对象应恢复明文");

            String stored;
            try (Connection c = ds.getConnection()) {
                stored = CompatAssertions.raw(c, u.getId(), "id_card");
            }
            assertTrue(stored.startsWith("ENC$"), "库中应为密文，实际：" + stored);

            MpUser loaded = m.selectById(u.getId());
            assertEquals("110***********1234", loaded.getIdCard(), "应解密后脱敏");
            assertTrue(loaded.getName().contains("*"));
        }
    }

    @Test
    @DisplayName("MP selectList 列表查询全部脱敏")
    void mpSelectList() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("甲", "13800000001", "110101199001010001", "L1"));
            m.insert(new MpUser("乙", "13800000002", "110101199001010002", "L2"));

            List<MpUser> all = m.selectList(null);
            assertEquals(2, all.size());
            for (MpUser x : all) {
                String id = x.getIdCard();
                assertTrue(id.startsWith("110***********"),
                        "每行都应脱敏，实际：" + id);
                assertTrue(x.getName().contains("*"));
            }
        }
    }

    @Test
    @DisplayName("Wrapper eq：参数键为 MPGENVAL，需从 SQL 片段反推列名")
    void mpQueryWrapperEquality() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("李四", "13900000001", "110101199002022345", "W-1"));

            QueryWrapper<MpUser> qw = new QueryWrapper<MpUser>();
            qw.eq("account_no", "W-1");

            List<MpUser> found = m.selectList(qw);
            assertEquals(1, found.size(), "QueryWrapper 等值查询应命中");
            assertEquals("W-1", found.get(0).getAccountNo());
        }
    }

    @Test
    @DisplayName("Wrapper 按实体条件查询：条件由 MP 内部依 entity 生成")
    void mpSelectByEntity() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("王五", "13700000001", "110101199003033456", "E-1"));

            MpUser probe = new MpUser();
            probe.setAccountNo("E-1");
            List<MpUser> found = m.selectList(new QueryWrapper<MpUser>(probe));
            assertEquals(1, found.size(), "按实体条件查询应命中");
        }
    }

    @Test
    @DisplayName("MP updateById：加密更新，入参恢复明文")
    void mpUpdateById() throws Exception {
        MpUser u = new MpUser("赵六", "13600000001", "110101199004044567", "U-1");
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(u);

            u.setIdCard("110101199005055678");
            assertEquals(1, m.updateById(u));
            assertEquals("110101199005055678", u.getIdCard(), "更新后入参应恢复明文");

            String stored;
            try (Connection c = ds.getConnection()) {
                stored = CompatAssertions.raw(c, u.getId(), "id_card");
            }
            assertTrue(stored.startsWith("ENC$"), "更新后库中仍为密文");

            MpUser reloaded = m.selectById(u.getId());
            assertEquals("110***********5678", reloaded.getIdCard());
        }
    }

    @Test
    @DisplayName("MP 自定义 SQL 的 @Param 参数加密")
    void mpCustomSqlParam() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("孙七", "13500000001", "110101199006066789", "C-1"));

            MpUser found = m.selectByAccountNo("C-1");
            assertNotNull(found, "自定义 SQL 的 @Param 也应被加密后查询");
            assertEquals("C-1", found.getAccountNo());
        }
    }

    @Test
    @DisplayName("Wrapper in 查询：多参数键且不误入 Wrapper 内部")
    void wrapperNotTreatedAsEntity() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("周八", "13400000001", "110101199007077890", "X-1"));

            QueryWrapper<MpUser> qw = new QueryWrapper<MpUser>();
            qw.in("account_no", Arrays.asList("X-1", "X-2"));
            List<MpUser> found = m.selectList(qw);
            assertEquals(1, found.size(), "in 查询应命中且不崩溃");
        }
    }

    @Test
    @DisplayName("同一会话二次查询不被缓存污染")
    void cacheNotPolluted() {
        MpUser u = new MpUser("吴九", "13300000001", "110101199008088901", "K-1");
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(u);

            MpUser a = m.selectById(u.getId());
            MpUser b = m.selectById(u.getId());
            assertEquals("133****0001", a.getMobile());
            assertEquals("133****0001", b.getMobile(), "二次查询必须仍为脱敏值");
        }
    }
}

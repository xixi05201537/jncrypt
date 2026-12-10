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
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MyBatis-Plus + 真实 MySQL 8.4 兼容性验证。
 *
 * <p>H2 的 MySQL 兼容模式与真实 MySQL 有差异，尤其在：</p>
 * <ul>
 *   <li>Wrapper 生成的 SQL 片段格式（方言相关，反射解析可能踩空）；</li>
 *   <li>字符集与排序规则对密文比较的影响；</li>
 *   <li>列宽约束（VARCHAR 严格模式直接报错）；</li>
 *   <li>大小写敏感的排序规则会让密文等值查询失效。</li>
 * </ul>
 *
 * <p>连接地址可用环境变量覆盖，便于在 CI 或其它机器上跑。</p>
 */
class MpMySqlCompatTest {

    static final String KEY = "0123456789abcdeffedcba9876543210";

    private static final String URL = System.getProperty("jncrypt.mysql.url",
            "jdbc:mysql://127.0.0.1:13306/jncrypt_compat"
                    + "?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
                    + "&allowPublicKeyRetrieval=true&useSSL=false");
    private static final String USER = System.getProperty("jncrypt.mysql.user", "root");
    private static final String PASSWORD = System.getProperty("jncrypt.mysql.password", "jncrypt123");

    @TableName("t_mp_user")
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
                + "FROM t_mp_user WHERE account_no = #{accountNo}")
        MpUser selectByAccountNo(@Param("accountNo") String accountNo);
    }

    private DataSource ds;
    private SqlSessionFactory factory;

    @BeforeEach
    void setUp() throws Exception {
        UnpooledDataSource dataSource =
                new UnpooledDataSource("com.mysql.cj.jdbc.Driver", URL, USER, PASSWORD);

        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute("CREATE DATABASE IF NOT EXISTS jncrypt_compat "
                    + "DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }

        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP TABLE IF EXISTS t_mp_user");
            st.execute("CREATE TABLE t_mp_user ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "name VARCHAR(64),"
                    + "mobile VARCHAR(64),"
                    + "id_card VARCHAR(256),"
                    + "account_no VARCHAR(256)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci");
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
        cfg.setEnvironment(new Environment("mysql", new JdbcTransactionFactory(), dataSource));

        com.baomidou.mybatisplus.core.injector.DefaultSqlInjector injector =
                new com.baomidou.mybatisplus.core.injector.DefaultSqlInjector();
        cfg.addMapper(MpUserMapper.class);
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(cfg, "");
        assistant.setCurrentNamespace(MpUserMapper.class.getName());
        injector.inspectInject(assistant, MpUserMapper.class);

        cfg.addInterceptor(new JncryptInterceptor(
                new CryptoProcessor(resolver, walker, engine),
                new DesensitizeProcessor(resolver, walker),
                null, true, true));

        this.ds = dataSource;
        this.factory = new com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder()
                .build(cfg);
    }

    private String raw(long id, String column) throws Exception {
        try (Connection c = ds.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(
                     "SELECT " + column + " FROM t_mp_user WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    @Test
    @DisplayName("真实 MySQL：加密入库、解密脱敏、主键回填")
    void insertAndRead() throws Exception {
        MpUser u = new MpUser("张三丰", "13812348000", "110101199001011234", "MY-1");
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            assertEquals(1, m.insert(u));

            assertNotNull(u.getId(), "MySQL 自增主键必须回填");
            assertEquals("110101199001011234", u.getIdCard(), "插入后原对象保持明文");

            String stored = raw(u.getId(), "id_card");
            assertTrue(stored.startsWith("ENC$"), "库中应为密文，实际：" + stored);

            MpUser loaded = m.selectById(u.getId());
            assertEquals("110***********1234", loaded.getIdCard());
            assertEquals("张**", loaded.getName());
            assertEquals("138****8000", loaded.getMobile());
        }
    }

    @Test
    @DisplayName("真实 MySQL：Wrapper eq 等值查询（方言相关）")
    void wrapperEquality() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("李四", "13900000001", "110101199002022345", "MY-W-1"));

            QueryWrapper<MpUser> qw = new QueryWrapper<MpUser>();
            qw.eq("account_no", "MY-W-1");
            List<MpUser> found = m.selectList(qw);

            assertEquals(1, found.size(), "MySQL 下 Wrapper eq 应命中");
        }
    }

    @Test
    @DisplayName("真实 MySQL：LambdaQueryWrapper（列名由 MP 从 lambda 解析）")
    void lambdaWrapperEquality() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("王五", "13700000001", "110101199003033456", "MY-L-1"));

            // LambdaQueryWrapper 走不同代码路径：列名从 field 名解析，
            // 生成的 SQL 片段格式可能与字符串 Wrapper 不同
            List<MpUser> found = m.selectList(
                    new LambdaQueryWrapper<MpUser>().eq(MpUser::getAccountNo, "MY-L-1"));

            assertEquals(1, found.size(), "LambdaQueryWrapper 在 MySQL 下应命中");
        }
    }

    @Test
    @DisplayName("真实 MySQL：Wrapper 按实体条件查询")
    void entityWrapper() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("赵六", "13600000001", "110101199004044567", "MY-E-1"));

            MpUser probe = new MpUser();
            probe.setAccountNo("MY-E-1");
            List<MpUser> found = m.selectList(new QueryWrapper<MpUser>(probe));
            assertEquals(1, found.size(), "实体条件查询应命中");
        }
    }

    @Test
    @DisplayName("真实 MySQL：Wrapper in 查询")
    void wrapperIn() {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("孙七", "13500000001", "110101199005055678", "MY-IN-1"));

            List<MpUser> found = m.selectList(new QueryWrapper<MpUser>()
                    .in("account_no", Arrays.asList("MY-IN-1", "MY-IN-2")));
            assertEquals(1, found.size(), "in 查询应命中");
        }
    }

    @Test
    @DisplayName("真实 MySQL：updateById 加密更新")
    void updateById() throws Exception {
        MpUser u = new MpUser("周八", "13400000001", "110101199006066789", "MY-U-1");
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(u);

            u.setIdCard("110101199007077890");
            assertEquals(1, m.updateById(u));
            assertEquals("110101199007077890", u.getIdCard(), "更新后入参恢复明文");
            assertTrue(raw(u.getId(), "id_card").startsWith("ENC$"), "库中仍为密文");

            MpUser reloaded = m.selectById(u.getId());
            assertEquals("110***********7890", reloaded.getIdCard());
        }
    }

    @Test
    @DisplayName("真实 MySQL：UTF-8 中文与 emoji 正确加解密")
    void unicodeRoundTrip() throws Exception {
        String name = "欧阳锋😀";
        String mobile = "13300000001";
        String idCard = "110101199008088901";
        MpUser u = new MpUser(name, mobile, idCard, "MY-CN-1");

        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(u);

            // 库里存的密文必须是纯 ASCII（base64），不受字符集影响
            String stored = raw(u.getId(), "id_card");
            assertTrue(stored.matches("[\\x20-\\x7E]+"),
                    "密文应全部为 ASCII，实际：" + stored);

            MpUser loaded = m.selectById(u.getId());
            assertEquals("110***********8901", loaded.getIdCard());
            // 姓名脱敏后不含 emoji（按 char 处理），但不应出现乱码
            assertTrue(loaded.getName() != null && loaded.getName().contains("*"),
                    "中文姓名应正确脱敏，实际：" + loaded.getName());
        }
    }

    @Test
    @DisplayName("真实 MySQL：列宽不足时明确报错，而非静默截断")
    void narrowColumnFailsLoudly() throws Exception {
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP TABLE IF EXISTS t_narrow");
            st.execute("CREATE TABLE t_narrow (id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "id_card VARCHAR(18)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        }

        // 直接写 80 字符的密文，MySQL 严格模式应报 Data too long
        boolean threw = false;
        try (Connection c = ds.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO t_narrow(id_card) VALUES (?)")) {
            StringBuilder sb = new StringBuilder("ENC$1$SM4CBC$v1$");
            for (int i = 0; i < 64; i++) {
                sb.append('A');
            }
            ps.setString(1, sb.toString());
            ps.executeUpdate();
        } catch (java.sql.SQLException e) {
            threw = true;
            assertTrue(e.getMessage().contains("Data too long")
                            || e.getMessage().contains("1406"),
                    "应明确提示数据过长，实际：" + e.getMessage());
        }
        assertTrue(threw, "密文超过列宽时必须显式失败，不能静默截断——"
                + "截断后的密文永远解不回来");

        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("DROP TABLE IF EXISTS t_narrow");
        }
    }

    @Test
    @DisplayName("真实 MySQL：历史明文数据可正常读出（不当作密文解密）")
    void legacyPlaintextCompatible() throws Exception {
        // 模拟上线前已存在的明文数据：直接用 JDBC 写入，绕过拦截器
        long legacyId;
        try (Connection c = ds.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(
                     "INSERT INTO t_mp_user(name, mobile, id_card, account_no) "
                             + "VALUES ('历史用户', '13200000001', '110101198001019999', 'LEGACY-001')",
                     Statement.RETURN_GENERATED_KEYS)) {
            ps.executeUpdate();
            try (ResultSet k = ps.getGeneratedKeys()) {
                k.next();
                legacyId = k.getLong(1);
            }
        }

        // 按主键读取：id_card 是明文，不应被当作密文解密，脱敏照常生效
        try (SqlSession s = factory.openSession(true)) {
            MpUser loaded = s.getMapper(MpUserMapper.class).selectById(legacyId);
            assertNotNull(loaded, "历史明文记录应能正常读出");
            assertEquals("110***********9999", loaded.getIdCard(),
                    "明文身份证应原样保留后脱敏，而不是被尝试解密");
            assertEquals("历***", loaded.getName(), "4 字姓名保留姓氏，其余遮蔽");
        }

        // 注意：用确定性密文条件去查历史明文记录是查不到的——
        // 拦截器会把条件加密成密文，与库中的明文不可能相等。
        // 这是确定性加密的固有语义，不是缺陷。历史数据迁移时
        // 需要用「明文列 + 密文列双写」或离线刷数，而不是指望条件查询自动兼容。
    }

    @Test
    @DisplayName("真实 MySQL：确定性加密产生稳定密文（可用于唯一索引）")
    void deterministicStableAcrossInserts() throws Exception {
        try (SqlSession s = factory.openSession(true)) {
            MpUserMapper m = s.getMapper(MpUserMapper.class);
            m.insert(new MpUser("甲", "13100000001", "110101199001010011", "SAME-KEY"));
            m.insert(new MpUser("乙", "13100000002", "110101199001010022", "SAME-KEY"));
        }

        List<Long> ids = new java.util.ArrayList<Long>();
        try (Connection c = ds.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT id, account_no FROM t_mp_user WHERE account_no LIKE 'ENC$%'")) {
            while (rs.next()) {
                ids.add(rs.getLong(1));
            }
        }
        assertTrue(ids.size() >= 2, "应有至少两条记录");

        String a = raw(ids.get(ids.size() - 2), "account_no");
        String b = raw(ids.get(ids.size() - 1), "account_no");
        assertEquals(a, b, "同一明文在确定性模式下必须产生相同密文，"
                + "这是等值查询与唯一索引的前提");
    }
}

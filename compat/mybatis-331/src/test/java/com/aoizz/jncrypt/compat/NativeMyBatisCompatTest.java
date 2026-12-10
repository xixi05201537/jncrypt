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
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 原生 MyBatis 兼容性验证。
 *
 * <p>同一个测试类被所有 MyBatis 版本组合复用，
 * 保证不同版本验证的是完全相同的语义。</p>
 */
class NativeMyBatisCompatTest {

    static final String KEY = "0123456789abcdeffedcba9876543210";

    private DataSource ds;
    private SqlSessionFactory factory;

    public interface UserMapper {
        @Insert("INSERT INTO t_user(name, mobile, id_card, account_no) "
                + "VALUES(#{name}, #{mobile}, #{idCard}, #{accountNo})")
        @Options(useGeneratedKeys = true, keyProperty = "id")
        int insert(CompatUser user);

        @Select("SELECT id, name, mobile, id_card AS idCard, account_no AS accountNo "
                + "FROM t_user WHERE id = #{id}")
        CompatUser selectById(@Param("id") Long id);

        @Select("SELECT id, name, mobile, id_card AS idCard, account_no AS accountNo FROM t_user")
        List<CompatUser> selectAll();

        @Select("SELECT id, name, mobile, id_card AS idCard, account_no AS accountNo "
                + "FROM t_user WHERE account_no = #{accountNo}")
        CompatUser selectByAccountNo(@Param("accountNo") String accountNo);

        @Insert("<script>INSERT INTO t_user(name, mobile, id_card, account_no) VALUES "
                + "<foreach collection='list' item='u' separator=','>"
                + "(#{u.name}, #{u.mobile}, #{u.idCard}, #{u.accountNo})"
                + "</foreach></script>")
        int insertBatch(@Param("list") List<CompatUser> users);
    }

    @BeforeEach
    void setUp() throws Exception {
        UnpooledDataSource dataSource = new UnpooledDataSource(
                "org.h2.Driver",
                "jdbc:h2:mem:compat_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1;MODE=MySQL",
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

        Configuration cfg = new Configuration(
                new Environment("compat", new JdbcTransactionFactory(), dataSource));
        cfg.addMapper(UserMapper.class);
        cfg.addInterceptor(new JncryptInterceptor(
                new CryptoProcessor(resolver, walker, engine),
                new DesensitizeProcessor(resolver, walker),
                null, true, true));

        this.ds = dataSource;
        this.factory = new SqlSessionFactoryBuilder().build(cfg);
    }

    @Test
    @DisplayName("入库加密 / 查询解密脱敏 / 主键回填")
    void endToEnd() throws Exception {
        CompatUser u = new CompatUser("张三丰", "13812348000", "110101199001011234", "ACC-1");
        try (SqlSession s = factory.openSession(true)) {
            s.getMapper(UserMapper.class).insert(u);
            CompatAssertions.assertWriteRestoresSource(u, "110101199001011234");

            String stored;
            try (Connection c = ds.getConnection()) {
                stored = CompatAssertions.raw(c, u.getId(), "id_card");
            }

            CompatUser loaded = s.getMapper(UserMapper.class).selectById(u.getId());
            CompatAssertions.assertInsertAndRead(stored, loaded.getIdCard(),
                    loaded.getName(), loaded.getMobile(), "110101199001011234");
        }
    }

    @Test
    @DisplayName("确定性加密支持等值查询")
    void deterministicQuery() {
        CompatUser u = new CompatUser("李四", "13900000001", "110101199002022345", "ACC-2");
        try (SqlSession s = factory.openSession(true)) {
            UserMapper m = s.getMapper(UserMapper.class);
            m.insert(u);

            CompatUser found = m.selectByAccountNo("ACC-2");
            assertTrue(found != null, "确定性加密应支持用明文等值查询");
            assertEquals(u.getId(), found.getId());
        }
    }

    @Test
    @DisplayName("批量插入 foreach 每个元素都加密并恢复")
    void batchInsert() throws Exception {
        java.util.List<CompatUser> users = new java.util.ArrayList<CompatUser>();
        users.add(new CompatUser("甲", "13800000001", "110101199001010001", "B1"));
        users.add(new CompatUser("乙", "13800000002", "110101199001010002", "B2"));

        try (SqlSession s = factory.openSession(true)) {
            s.getMapper(UserMapper.class).insertBatch(users);

            assertEquals("110101199001010001", users.get(0).getIdCard(),
                    "批量插入后每个对象都应恢复明文");

            List<CompatUser> all = s.getMapper(UserMapper.class).selectAll();
            assertEquals(2, all.size());
            for (CompatUser x : all) {
                assertTrue(x.getIdCard().startsWith("110***********"),
                        "列表结果应已脱敏：" + x.getIdCard());
            }

            try (Connection c = ds.getConnection()) {
                for (CompatUser x : all) {
                    assertTrue(CompatAssertions.raw(c, x.getId(), "id_card").startsWith("ENC$"));
                }
            }
        }
    }

    @Test
    @DisplayName("同会话二次查询不被缓存污染")
    void cacheNotPolluted() {
        CompatUser u = new CompatUser("王五", "13700000001", "110101199003033456", "ACC-3");
        try (SqlSession s = factory.openSession(true)) {
            UserMapper m = s.getMapper(UserMapper.class);
            m.insert(u);

            CompatUser a = m.selectById(u.getId());
            CompatUser b = m.selectById(u.getId());
            assertEquals("137****0001", a.getMobile());
            assertEquals("137****0001", b.getMobile(), "二次查询必须仍为脱敏值");
        }
    }
}

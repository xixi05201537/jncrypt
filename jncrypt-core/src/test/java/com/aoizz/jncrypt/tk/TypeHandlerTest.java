package com.aoizz.jncrypt.tk;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.Results;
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
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 类型处理器测试。
 *
 * <p>验证「不改造实体、只在 Mapper 声明」的接入方式。</p>
 */
class TypeHandlerTest {

    private static final String KEY = "0123456789abcdeffedcba9876543210";

    /** 普通 POJO，完全没有 Jncrypt 注解。 */
    public static class Account {
        private Long id;
        private String holder;
        private String cardNo;
        private Long secretId;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getHolder() { return holder; }
        public void setHolder(String holder) { this.holder = holder; }
        public String getCardNo() { return cardNo; }
        public void setCardNo(String cardNo) { this.cardNo = cardNo; }
        public Long getSecretId() { return secretId; }
        public void setSecretId(Long secretId) { this.secretId = secretId; }
    }

    public interface AccountMapper {
        @Insert("INSERT INTO t_account(holder, card_no, secret_id) "
                + "VALUES(#{holder}, #{cardNo, typeHandler=com.aoizz.jncrypt.tk.EncryptStringTypeHandler}, "
                + "#{secretId, typeHandler=com.aoizz.jncrypt.tk.EncryptLongTypeHandler})")
        @Options(useGeneratedKeys = true, keyProperty = "id")
        int insert(Account a);

        @Select("SELECT id, holder, card_no, secret_id FROM t_account WHERE id = #{id}")
        @Results({
                @Result(column = "id", property = "id"),
                @Result(column = "holder", property = "holder"),
                @Result(column = "card_no", property = "cardNo",
                        typeHandler = EncryptStringTypeHandler.class),
                @Result(column = "secret_id", property = "secretId",
                        typeHandler = EncryptLongTypeHandler.class)
        })
        Account selectById(@Param("id") Long id);
    }

    private DataSource ds;
    private SqlSessionFactory factory;

    @BeforeEach
    void setUp() throws Exception {
        UnpooledDataSource dataSource = new UnpooledDataSource(
                "org.h2.Driver",
                "jdbc:h2:mem:tk_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1;MODE=MySQL",
                "sa", "");
        try (Connection c = dataSource.getConnection()) {
            c.createStatement().execute("CREATE TABLE t_account ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "holder VARCHAR(64),"
                    + "card_no VARCHAR(512),"
                    + "secret_id VARCHAR(512))");
        }

        Map<String, CryptoAlgorithm> algs = new HashMap<>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
        CryptoEngine engine = new CryptoEngine(algs,
                new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
                FailStrategy.RETURN_ORIGINAL);

        // 注入引擎（实际由 starter 自动完成）
        AbstractCryptTypeHandler.setGlobalEngine(engine);

        Configuration cfg = new Configuration(
                new Environment("tk", new JdbcTransactionFactory(), dataSource));
        cfg.addMapper(AccountMapper.class);

        this.ds = dataSource;
        this.factory = new SqlSessionFactoryBuilder().build(cfg);
    }

    @Test
    @DisplayName("TypeHandler：入库加密、出库解密，实体无需任何注解")
    void encryptAndDecrypt() throws Exception {
        Account a = new Account();
        a.setHolder("张三丰");
        a.setCardNo("6222020200099998888");
        a.setSecretId(110101199001011234L);

        try (SqlSession s = factory.openSession(true)) {
            s.getMapper(AccountMapper.class).insert(a);
            assertNotNull(a.getId());

            // 直连查库：card_no 与 secret_id 应是密文
            String rawCard = raw(a.getId(), "card_no");
            String rawSecret = raw(a.getId(), "secret_id");
            String rawHolder = raw(a.getId(), "holder");

            assertTrue(rawCard.startsWith("ENC$"), "card_no 应加密，实际：" + rawCard);
            assertTrue(rawSecret.startsWith("ENC$"), "secret_id 应加密，实际：" + rawSecret);
            assertEquals("张三丰", rawHolder, "holder 无 handler，应保持明文");

            // 通过 MyBatis 读回：应已解密
            Account loaded = s.getMapper(AccountMapper.class).selectById(a.getId());
            assertEquals("6222020200099998888", loaded.getCardNo());
            assertEquals(Long.valueOf(110101199001011234L), loaded.getSecretId());
        }
    }

    @Test
    @DisplayName("TypeHandler：Long 字段解密后能还原类型")
    void longFieldRoundTrip() {
        Account a = new Account();
        a.setHolder("李四");
        a.setCardNo("6222000011112222");
        a.setSecretId(13812345678L);

        try (SqlSession s = factory.openSession(true)) {
            s.getMapper(AccountMapper.class).insert(a);

            Account loaded = s.getMapper(AccountMapper.class).selectById(a.getId());
            assertEquals(Long.valueOf(13812345678L), loaded.getSecretId(),
                    "加密后以字符串存储，读取时应解析回 Long");
        }
    }

    @Test
    @DisplayName("TypeHandler：历史明文数据可正常读出")
    void legacyPlaintextCompatible() throws Exception {
        // 直接写明文（绕过 TypeHandler）
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("INSERT INTO t_account(holder, card_no, secret_id) "
                    + "VALUES ('历史用户', '6222999988887777', '123456')");
        }

        Long id = java.util.Optional.ofNullable(
                queryOneLong("SELECT id FROM t_account WHERE holder='历史用户'")).orElse(-1L);

        try (SqlSession s = factory.openSession(true)) {
            Account loaded = s.getMapper(AccountMapper.class).selectById(id);
            assertNotNull(loaded);
            assertEquals("6222999988887777", loaded.getCardNo(),
                    "非密文应原样返回，支持渐进迁移");
            assertEquals(Long.valueOf(123456L), loaded.getSecretId());
        }
    }

    private String raw(Long id, String column) {
        try (Connection c = ds.getConnection();
             java.sql.PreparedStatement ps = c.prepareStatement(
                     "SELECT " + column + " FROM t_account WHERE id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Long queryOneLong(String sql) {
        try (Connection c = ds.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : null;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

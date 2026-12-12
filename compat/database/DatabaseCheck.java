package com.aoizz.jncrypt.compat;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.mybatis.DatabaseDialect;
import com.aoizz.jncrypt.mybatis.JncryptInterceptor;
import org.apache.ibatis.annotations.*;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.*;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.apache.ibatis.type.JdbcType;

import javax.sql.DataSource;
import java.sql.*;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class DatabaseCheck {
    private static final String TABLE = "jnc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    private static final String ACCOUNT = "测试🍊'_%" + String.join("", Collections.nCopies(600, "A"));
    private static final String CARD = "110101199003071234";

    interface Mapper {
        @Insert("INSERT INTO ${probe} (id, id_card, account_no) VALUES (#{id}, #{idCard}, #{accountNo})")
        void insert(CompatUser user);

        @Update("UPDATE ${probe} SET account_no = #{accountNo} WHERE id = #{id}")
        void update(CompatUser user);

        @Delete("DELETE FROM ${probe} WHERE id = #{id}")
        void delete(long id);

        @Select("SELECT id, id_card, account_no FROM ${probe} WHERE account_no = #{accountNo}")
        List<CompatUser> find(@Param("accountNo") String account);

        @Select("<script>SELECT id, id_card, account_no FROM ${probe} WHERE account_no IN "
                + "<foreach collection='keys' item='candidate' open='(' separator=',' close=')'>"
                + "#{candidate}</foreach></script>")
        List<CompatUser> versions(@Param("keys") List<String> keys);
    }

    private static SqlSessionFactory factory(DataSource source, CryptoEngine engine) {
        MetaResolver resolver = new MetaResolver();
        ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
        Configuration config = new Configuration(new Environment("matrix", new JdbcTransactionFactory(), source));
        config.setJdbcTypeForNull(JdbcType.VARCHAR);
        config.setMapUnderscoreToCamelCase(true);
        java.util.Properties variables = new java.util.Properties();
        variables.setProperty("probe", TABLE);
        config.setVariables(variables);
        config.addInterceptor(new JncryptInterceptor(new CryptoProcessor(resolver, walker, engine),
                new DesensitizeProcessor(resolver, walker), null, true, true));
        config.addMapper(Mapper.class);
        return new SqlSessionFactoryBuilder().build(config);
    }

    private static CryptoEngine engine(boolean rotate) {
        StaticKeyProvider provider = rotate ? new StaticKeyProvider("new", "v2", Collections.singletonMap("v1", "old"))
                : new StaticKeyProvider("old", "v1");
        return new CryptoEngine(Collections.singletonMap(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm()),
                provider, Sm4CbcAlgorithm.NAME, FailStrategy.THROW);
    }

    private static void check(boolean ok, String operation) {
        if (!ok) {
            throw new AssertionError(operation);
        }
    }

    private static String ddl(DatabaseDialect dialect) {
        String column = dialect.cipherColumn(1600);
        String columns = " (id BIGINT NOT NULL, id_card " + column + ", account_no " + column + ")";
        switch (dialect) {
            case ORACLE:
                return columns.replace("BIGINT", "NUMBER(19)");
            case CLICKHOUSE:
                return columns.replace("BIGINT NOT NULL", "Int64") + " ENGINE=MergeTree ORDER BY id";
            case DORIS:
            case STARROCKS:
                return columns + " DUPLICATE KEY(id) DISTRIBUTED BY HASH(id) BUCKETS 1 PROPERTIES ('replication_num'='1')";
            default:
                return columns;
        }
    }

    private static void exercise(DataSource source, Statement statement, boolean analytical) throws Exception {
        CryptoEngine old = engine(false);
        CryptoEngine current = engine(true);
        SqlSessionFactory factory = factory(source, current);
        CompatUser user = new CompatUser(null, null, CARD, ACCOUNT);
        user.setId(1L);
        try (SqlSession session = factory(source, old).openSession(true)) {
            session.getMapper(Mapper.class).insert(user);
            check(ACCOUNT.equals(user.getAccountNo()) && CARD.equals(user.getIdCard()), "restore");
        }
        try (SqlSession session = factory.openSession(true)) {
            Mapper mapper = session.getMapper(Mapper.class);
            user.setId(2L);
            mapper.insert(user);
            user.setId(3L);
            user.setIdCard(null);
            mapper.insert(user);
            List<CompatUser> found = mapper.find(ACCOUNT);
            check(found.size() == 2 && mapper.find(ACCOUNT).size() == 2, "equality and cache");
            check(mapper.find(ACCOUNT + "x").isEmpty(), "negative equality");
            List<CompatUser> all = mapper.versions(current.encryptForEquality(ACCOUNT, null));
            check(all.size() == 3, "rotation");
            for (CompatUser row : all) {
                check(ACCOUNT.equals(row.getAccountNo()), "unicode");
                check(row.getId() == 3L ? row.getIdCard() == null : row.getIdCard().contains("*"), "null/mask");
            }
        }
        try (ResultSet rows = statement.executeQuery("SELECT id_card,account_no FROM " + TABLE + " WHERE id=1")) {
            check(rows.next() && old.isCipher(rows.getString(1)) && old.isCipher(rows.getString(2)), "raw storage");
            check(CARD.equals(current.decrypt(rows.getString(1))), "legacy decryption");
        }
        if (analytical) {
            return;
        }
        try (SqlSession session = factory.openSession(ExecutorType.BATCH, false)) {
            for (long index = 4; index <= 6; index++) {
                user.setId(index);
                session.getMapper(Mapper.class).insert(user);
            }
            session.flushStatements();
            session.rollback();
        }
        try (SqlSession session = factory.openSession(false)) {
            Mapper mapper = session.getMapper(Mapper.class);
            check(mapper.find(ACCOUNT).size() == 2, "batch rollback");
            user.setId(2L);
            user.setAccountNo("changed");
            mapper.update(user);
            check(mapper.find("changed").size() == 1, "update");
            mapper.delete(2L);
            check(mapper.find("changed").isEmpty(), "delete");
            session.commit();
        }
    }

    public static void main(String[] args) throws Exception {
        DatabaseDialect dialect = DatabaseDialect.valueOf(args[0]);
        DataSource source = new UnpooledDataSource(args[1], System.getenv("JNC_URL"),
                System.getenv("JNC_USER"), System.getenv("JNC_PASSWORD"));
        boolean analytical = dialect == DatabaseDialect.CLICKHOUSE || dialect == DatabaseDialect.DORIS
                || dialect == DatabaseDialect.STARROCKS;
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            DatabaseMetaData metadata = connection.getMetaData();
            System.out.println(dialect + " metadata=" + DatabaseDialect.detect(metadata) + " " + metadata.getDatabaseProductVersion());
            statement.execute("CREATE TABLE " + TABLE + ddl(dialect));
            try {
                exercise(source, statement, analytical);
            } finally {
                statement.execute("DROP TABLE " + TABLE);
            }
        }
        System.out.println("PASS " + dialect + (analytical ? " analytical" : " transactional"));
    }
}

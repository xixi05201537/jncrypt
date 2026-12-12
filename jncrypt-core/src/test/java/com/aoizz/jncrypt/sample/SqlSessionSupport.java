package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.mybatis.JncryptInterceptor;
import com.aoizz.jncrypt.mybatis.StatementFilter;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;

/** 构建 H2 + 拦截器的 SqlSessionFactory，供集成测试使用。 */
final class SqlSessionSupport {

    static final String KEY = "0123456789abcdeffedcba9876543210";
    static final String JDBC_URL =
            "jdbc:h2:mem:jncrypt_test;DB_CLOSE_DELAY=-1;MODE=MySQL";

    private SqlSessionSupport() {
    }

    static DataSource createDataSource() {
        UnpooledDataSource ds = new UnpooledDataSource("org.h2.Driver", JDBC_URL, "sa", "");
        try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
            st.execute("DROP TABLE IF EXISTS t_user");
            st.execute("CREATE TABLE t_user ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                    + "name VARCHAR(64),"
                    + "mobile VARCHAR(64),"
                    + "id_card VARCHAR(256),"
                    + "search_key VARCHAR(256),"
                    + "remark VARCHAR(512))");
        } catch (Exception e) {
            throw new IllegalStateException("初始化测试库失败", e);
        }
        return ds;
    }

    static SqlSessionFactory createFactory(DataSource ds) {
        return createFactory(ds, true, true, StatementFilter.ALLOW_ALL, KEY);
    }

    static SqlSessionFactory createFactory(DataSource ds, boolean desensitizeEnabled,
                                          boolean encryptEnabled, StatementFilter filter,
                                          String key) {
        Map<String, CryptoAlgorithm> algs = new HashMap<>();
        algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());

        CryptoEngine cryptoEngine = new CryptoEngine(algs,
                new StaticKeyProvider(key, "v1"), Sm4CbcAlgorithm.NAME, FailStrategy.RETURN_ORIGINAL);
        return createFactory(ds, desensitizeEnabled, encryptEnabled, filter, cryptoEngine);
    }

    static SqlSessionFactory createFactory(DataSource ds, boolean desensitizeEnabled,
                                          boolean encryptEnabled, StatementFilter filter,
                                          CryptoEngine cryptoEngine) {
        MetaResolver resolver = new MetaResolver();
        ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
        CryptoProcessor cryptoProcessor = new CryptoProcessor(resolver, walker, cryptoEngine);
        DesensitizeProcessor desensitizeProcessor =
                new DesensitizeProcessor(resolver, walker);

        JncryptInterceptor interceptor = new JncryptInterceptor(
                cryptoProcessor, desensitizeProcessor, filter, encryptEnabled, desensitizeEnabled);

        Configuration cfg = new Configuration(
                new Environment("test", new JdbcTransactionFactory(), ds));
        cfg.addMapper(UserMapper.class);
        cfg.addInterceptor(interceptor);
        return new SqlSessionFactoryBuilder().build(cfg);
    }

    static void clearTable(SqlSessionFactory factory) {
        try (SqlSession s = factory.openSession(true)) {
            s.getConnection().createStatement().execute("DELETE FROM t_user");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}

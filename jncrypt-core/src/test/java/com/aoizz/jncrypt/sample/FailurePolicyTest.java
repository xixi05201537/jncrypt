package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.mybatis.StatementFilter;
import com.aoizz.jncrypt.spi.DesensitizeHandler;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FailurePolicyTest {
    private static CryptoEngine engine(StaticKeyProvider provider, FailStrategy strategy) {
        return new CryptoEngine(Collections.singletonMap(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm()),
                provider, Sm4CbcAlgorithm.NAME, strategy);
    }

    private static SqlSessionFactory factory(DataSource database, CryptoEngine engine) {
        return SqlSessionSupport.createFactory(database, false, true, StatementFilter.ALLOW_ALL, engine);
    }

    @Test
    void writeFailureHonorsPolicyAndRestoresEarlierFields() throws Exception {
        for (FailStrategy strategy : FailStrategy.values()) {
            DataSource database = SqlSessionSupport.createDataSource();
            StaticKeyProvider provider = new StaticKeyProvider("test-key", "v1") {
                private int calls;

                @Override
                public KeyEntry primary() {
                    if (++calls == 2) {
                        throw new IllegalStateException("KMS unavailable");
                    }
                    return super.primary();
                }
            };
            User user = new User("Alice", null, "card", "account");
            try (SqlSession session = factory(database, engine(provider, strategy)).openSession(true)) {
                UserMapper mapper = session.getMapper(UserMapper.class);
                if (strategy == FailStrategy.THROW) {
                    assertThrows(RuntimeException.class, () -> mapper.insert(user));
                } else {
                    assertEquals(1, mapper.insert(user));
                }
                assertEquals("card", user.getIdCard());
                assertEquals("account", user.getSearchKey());
            }
            try (Connection connection = database.getConnection();
                 ResultSet rows = connection.createStatement().executeQuery("select id_card, search_key from t_user")) {
                assertEquals(strategy != FailStrategy.THROW, rows.next());
                if (strategy != FailStrategy.THROW) {
                    assertNotEquals("card", rows.getString(1));
                    assertEquals(strategy == FailStrategy.NULL ? null : "account", rows.getString(2));
                }
            }
        }
    }

    public static class BrokenMask implements DesensitizeHandler {
        public String mask(String plain, DesensitizeMeta meta) {
            throw new IllegalStateException("mask unavailable");
        }
    }

    static class Record {
        @Desensitize(handler = BrokenMask.class)
        String secret = "private";
    }

    @Test
    void maskingHonorsPolicyForRepeatedReferencesAndBothCopyModes() {
        MetaResolver resolver = new MetaResolver();
        for (boolean copy : new boolean[]{true, false}) {
            for (FailStrategy strategy : FailStrategy.values()) {
                DesensitizeProcessor processor = new DesensitizeProcessor(resolver,
                        new ObjectGraphWalker(resolver, 8), copy, strategy);
                Record record = new Record();
                if (strategy == FailStrategy.THROW) {
                    assertThrows(IllegalStateException.class, () -> processor.desensitize(record));
                } else {
                    List<?> masked = (List<?>) processor.desensitize(Arrays.asList(record, record));
                    assertSame(masked.get(0), masked.get(1));
                    assertEquals(strategy == FailStrategy.NULL ? null : "private", ((Record) masked.get(0)).secret);
                    if (copy) {
                        assertEquals("private", record.secret);
                    }
                }
            }
        }
    }

    @Test
    void rotationIncludesOldAndNewCiphertextsAndRejectsMissingKeys() {
        CryptoEngine old = engine(new StaticKeyProvider("old", "v1"), FailStrategy.THROW);
        CryptoEngine current = engine(new StaticKeyProvider("new", "v2",
                Collections.singletonMap("v1", "old")), FailStrategy.THROW);
        String first = old.encrypt("account", null, "EQUAL");
        String second = current.encrypt("account", null, "EQUAL");
        assertNotEquals(first, second);
        assertEquals(Arrays.asList(second, first), current.encryptForEquality("account", null));
        assertEquals("account", current.decrypt(first));
        assertThrows(IllegalStateException.class, () -> old.decrypt(second));
    }
}

package com.aoizz.jncrypt.autoconfigure;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.mybatis.JncryptInterceptor;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.DatabaseIdProvider;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfigurationTest {
    private AnnotationConfigApplicationContext application(Map<String, Object> settings) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture", settings));
        context.register(JncryptAutoConfiguration.class, JncryptInterceptorRegistrar.class);
        return context;
    }

    private SqlSessionFactory factory(String name) {
        UnpooledDataSource source = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + name, "sa", "");
        return new SqlSessionFactoryBuilder().build(new Configuration(new Environment(name,
                new JdbcTransactionFactory(), source)));
    }

    @Test
    void multipleFactoriesRegisterExactlyOnceAndBindOverrides() throws Exception {
        Map<String, Object> properties = new HashMap<>();
        properties.put("jncrypt.crypto.key", "example");
        properties.put("jncrypt.crypto.key-version", "v2");
        properties.put("jncrypt.crypto.legacy-keys.v1", "old");
        properties.put("jncrypt.crypto.fail-strategy", "THROW");
        properties.put("jncrypt.crypto.decrypt-fail-strategy", "NULL");
        properties.put("jncrypt.crypto.enabled", true);
        properties.put("jncrypt.mybatis.database-type", "postgresql");
        properties.put("jncrypt.mybatis.intercept-write", false);
        properties.put("jncrypt.mybatis.exclude-statements", "private.read");
        properties.put("jncrypt.mybatis.exclude-patterns", "internal.*");
        properties.put("jncrypt.mybatis.include-patterns", "public.*");
        properties.put("jncrypt.desensitize.enabled", true);
        properties.put("jncrypt.desensitize.ignore-packages", "example.skip");
        properties.put("jncrypt.desensitize.mask-char", "#");
        properties.put("jncrypt.desensitize.max-depth", 4);
        properties.put("jncrypt.desensitize.copy-on-read", false);
        properties.put("jncrypt.desensitize.fail-strategy", "NULL");
        try (AnnotationConfigApplicationContext context = application(properties)) {
            context.registerBean("primary", SqlSessionFactory.class, () -> factory("primary"));
            context.registerBean("other", SqlSessionFactory.class, () -> factory("other"));
            context.refresh();
            context.getBean(JncryptInterceptorRegistrar.class).afterSingletonsInstantiated();
            assertEquals(2, context.getBeansOfType(SqlSessionFactory.class).size());
            for (SqlSessionFactory factory : context.getBeansOfType(SqlSessionFactory.class).values()) {
                assertEquals(1, factory.getConfiguration().getInterceptors().size());
                assertSame(context.getBean(JncryptInterceptor.class), factory.getConfiguration().getInterceptors().get(0));
            }
            assertEquals("postgresql", context.getBean(DatabaseIdProvider.class).getDatabaseId(null));
            JncryptProperties bound = context.getBean(JncryptProperties.class);
            assertTrue(bound.isEnabled());
            assertEquals('#', bound.getDesensitize().getMaskChar());
            assertFalse(bound.getMybatis().isInterceptWrite());
            assertNull(context.getBean(CryptoEngine.class).decrypt("ENC$invalid"));
        }
    }

    @Test
    void disabledNeedsNoKey() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("jncrypt.enabled", false);
        try (AnnotationConfigApplicationContext context = application(settings)) {
            context.refresh();
            assertTrue(context.getBeansOfType(CryptoEngine.class).isEmpty());
            assertTrue(context.getBeansOfType(JncryptInterceptor.class).isEmpty());
        }
    }

    @Test
    void blankKeyFailsAtStartup() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("jncrypt.crypto.key", "  ");
        try (AnnotationConfigApplicationContext context = application(settings)) {
            org.springframework.beans.BeansException failure = assertThrows(org.springframework.beans.BeansException.class, context::refresh);
            assertTrue(failure.getMostSpecificCause().getMessage().contains("jncrypt.crypto.key"));
        }
    }
}

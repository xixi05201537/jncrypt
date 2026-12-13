package com.aoizz.jncrypt.autoconfigure;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.tk.AbstractCryptTypeHandler;
import com.aoizz.jncrypt.mybatis.JncryptDatabaseIdProvider;
import com.aoizz.jncrypt.mybatis.JncryptInterceptor;
import com.aoizz.jncrypt.mybatis.StatementFilter;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


/**
 * 自动装配。
 *
 * <p>引入 starter 后无需任何代码即可生效，用户只需打注解、配密钥。</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass({SqlSessionFactory.class, JncryptInterceptor.class})
@ConditionalOnProperty(prefix = "jncrypt", name = "enabled", havingValue = "true", matchIfMissing = true)
@org.springframework.context.annotation.Import(JncryptEngineConfiguration.class)
@AutoConfigureAfter(name = {
        "org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration",
        "org.mybatis.spring.boot.autoconfigure.MybatisLanguageDriverAutoConfiguration"
})
public class JncryptAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(JncryptAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(org.apache.ibatis.mapping.DatabaseIdProvider.class)
    @ConditionalOnProperty(prefix = "jncrypt.mybatis", name = "database-type")
    public JncryptDatabaseIdProvider jncryptDatabaseIdProvider(JncryptProperties properties) {
        return new JncryptDatabaseIdProvider(properties.getMybatis().getDatabaseType());
    }

    @Bean
    @ConditionalOnMissingBean
    public JncryptInterceptor jncryptInterceptor(CryptoEngine engine, CryptoProcessor cryptoProcessor,
                                                 DesensitizeProcessor desensitizeProcessor,
                                                 JncryptProperties properties) {
        AbstractCryptTypeHandler.setGlobalEngine(engine);
        JncryptProperties.Mybatis mc = properties.getMybatis();
        StatementFilter filter = StatementFilter.of(
                mc.getExcludeStatements(), mc.getExcludePatterns(), mc.getIncludePatterns());

        log.info("Jncrypt 已启用：脱敏={}, 加密={}, 算法={}",
                properties.getDesensitize().isEnabled(),
                properties.getCrypto().isEnabled(),
                properties.getCrypto().getAlgorithm());

        return new JncryptInterceptor(
                cryptoProcessor,
                desensitizeProcessor,
                filter,
                mc.isInterceptWrite() && properties.getCrypto().isEnabled(),
                properties.getDesensitize().isEnabled());
    }
}

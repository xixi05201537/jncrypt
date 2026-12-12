package com.aoizz.jncrypt.autoconfigure;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.aes.AesGcmAlgorithm;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.crypto.sm4.Sm4EcbDeterministicAlgorithm;
import com.aoizz.jncrypt.tk.AbstractCryptTypeHandler;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.mybatis.JncryptDatabaseIdProvider;
import com.aoizz.jncrypt.mybatis.JncryptInterceptor;
import com.aoizz.jncrypt.mybatis.StatementFilter;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import com.aoizz.jncrypt.spi.KeyProvider;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * 自动装配。
 *
 * <p>引入 starter 后无需任何代码即可生效，用户只需打注解、配密钥。</p>
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass({SqlSessionFactory.class, JncryptInterceptor.class})
@ConditionalOnProperty(prefix = "jncrypt", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(JncryptProperties.class)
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
    public MetaResolver jncryptMetaResolver(JncryptProperties properties) {
        return new MetaResolver(properties.getDesensitize().getIgnorePackages());
    }

    @Bean
    @ConditionalOnMissingBean
    public ObjectGraphWalker jncryptObjectGraphWalker(MetaResolver resolver,
                                                      JncryptProperties properties) {
        return new ObjectGraphWalker(resolver, properties.getDesensitize().getMaxDepth());
    }

    @Bean
    @ConditionalOnMissingBean
    public KeyProvider jncryptKeyProvider(JncryptProperties properties) {
        JncryptProperties.Crypto cfg = properties.getCrypto();
        if (cfg.getKey() == null || cfg.getKey().trim().isEmpty()) {
            throw new IllegalStateException(
                    "未配置 jncrypt.crypto.key。请通过环境变量或配置中心注入密钥："
                            + "jncrypt.crypto.key=${JNCRYPT_KEY}");
        }
        return new StaticKeyProvider(cfg.getKey(), cfg.getKeyVersion(), cfg.getLegacyKeys());
    }

    @Bean
    @ConditionalOnMissingBean
    public CryptoEngine jncryptCryptoEngine(KeyProvider keyProvider,
                                            JncryptProperties properties,
                                            ObjectProvider<CryptoAlgorithm> customAlgorithms) {
        Map<String, CryptoAlgorithm> algs = new HashMap<>();

        // ── 预设算法：开箱即用，用户可覆盖 ──
        // SM4CBC  ：国密 CBC，随机 IV，默认
        // SM4DET  ：SM4 确定性，支持等值查询
        // AESGCM  ：AES-256-GCM，带完整性校验
        register(algs, new Sm4CbcAlgorithm());
        register(algs, new Sm4EcbDeterministicAlgorithm());
        register(algs, new AesGcmAlgorithm());

        // 用户自定义算法优先，可用于覆盖内置实现
        customAlgorithms.orderedStream().forEach(a -> register(algs, a));

        JncryptProperties.Crypto cfg = properties.getCrypto();
        CryptoEngine engine = new CryptoEngine(algs, keyProvider, cfg.getAlgorithm(),
                cfg.getFailStrategy(), cfg.getDecryptFailStrategy());

        // 类型处理器需要引擎，这里做静态注入
        AbstractCryptTypeHandler.setGlobalEngine(engine);

        // 启动自检：把「密钥配错 → 静默明文读写」变成「启动即失败」
        engine.selfCheck();
        log.info("Jncrypt 加密自检通过，算法={}，密钥版本={}",
                engine.defaultAlgorithm(), keyProvider.primary().version());

        return engine;
    }

    /** 注册算法；同名时后注册的覆盖先注册的。 */
    private static void register(Map<String, CryptoAlgorithm> algs, CryptoAlgorithm alg) {
        algs.put(alg.name().toUpperCase(java.util.Locale.ROOT), alg);
    }

    @Bean
    @ConditionalOnMissingBean
    public CryptoProcessor jncryptCryptoProcessor(MetaResolver resolver,
                                                  ObjectGraphWalker walker,
                                                  CryptoEngine engine) {
        return new CryptoProcessor(resolver, walker, engine);
    }

    @Bean
    @ConditionalOnMissingBean
    public DesensitizeProcessor jncryptDesensitizeProcessor(MetaResolver resolver,
                                                            ObjectGraphWalker walker,
                                                            JncryptProperties properties) {
        boolean copyOnRead = properties.getDesensitize().isCopyOnRead();
        if (!copyOnRead) {
            log.warn("jncrypt.desensitize.copy-on-read=false：脱敏将原地修改查询结果。"
                    + "若一级缓存作用域为 SESSION（默认），缓存会被写入脱敏值，"
                    + "同一会话后续查询可能拿到已脱敏的脏数据");
        }
        return new DesensitizeProcessor(resolver, walker, copyOnRead,
                properties.getDesensitize().getFailStrategy());
    }

    @Bean
    @ConditionalOnMissingBean
    public JncryptInterceptor jncryptInterceptor(CryptoProcessor cryptoProcessor,
                                                 DesensitizeProcessor desensitizeProcessor,
                                                 JncryptProperties properties) {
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

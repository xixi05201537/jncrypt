package com.aoizz.jncrypt.autoconfigure;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.BuiltinAlgorithms;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import com.aoizz.jncrypt.spi.KeyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JncryptProperties.class)
public class JncryptEngineConfiguration {
    private static final Logger log = LoggerFactory.getLogger(JncryptEngineConfiguration.class);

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
        Map<String, CryptoAlgorithm> algs = BuiltinAlgorithms.create();

        // 用户自定义算法优先，可用于覆盖内置实现
        customAlgorithms.orderedStream().forEach(a -> register(algs, a));

        JncryptProperties.Crypto cfg = properties.getCrypto();
        CryptoEngine engine = new CryptoEngine(algs, keyProvider, cfg.getAlgorithm(),
                cfg.getFailStrategy(), cfg.getDecryptFailStrategy());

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
}

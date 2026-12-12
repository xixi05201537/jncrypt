package com.aoizz.jncrypt.autoconfigure;

import com.aoizz.jncrypt.enums.FailStrategy;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 配置项。前缀 {@code jncrypt}。
 */
@ConfigurationProperties(prefix = "jncrypt")
public class JncryptProperties {

    /** 总开关。关闭后所有拦截与自动装配都不生效。 */
    private boolean enabled = true;

    private Desensitize desensitize = new Desensitize();
    private Crypto crypto = new Crypto();
    private Mybatis mybatis = new Mybatis();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Desensitize getDesensitize() {
        return desensitize;
    }

    public void setDesensitize(Desensitize desensitize) {
        this.desensitize = desensitize;
    }

    public Crypto getCrypto() {
        return crypto;
    }

    public void setCrypto(Crypto crypto) {
        this.crypto = crypto;
    }

    public Mybatis getMybatis() {
        return mybatis;
    }

    public void setMybatis(Mybatis mybatis) {
        this.mybatis = mybatis;
    }

    /** 脱敏配置。 */
    public static class Desensitize {
        private FailStrategy failStrategy = FailStrategy.THROW;

        public FailStrategy getFailStrategy() {
            return failStrategy;
        }

        public void setFailStrategy(FailStrategy failStrategy) {
            this.failStrategy = failStrategy;
        }


        private boolean enabled = true;

        /**
         * 读取时是否复制后再改（写时复制）。
         *
         * <p>默认 true。关闭会原地修改查询结果，在一级缓存为 SESSION 作用域时
         * 会把脱敏值写进缓存，导致后续查询拿到脏数据。</p>
         */
        private boolean copyOnRead = true;

        /** 最大递归深度。 */
        private int maxDepth = 8;

        /** 默认遮蔽字符。 */
        private char maskChar = '*';

        /** 额外跳过的包前缀，其中的类不会被递归进入。 */
        private List<String> ignorePackages = new ArrayList<>();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isCopyOnRead() {
            return copyOnRead;
        }

        public void setCopyOnRead(boolean copyOnRead) {
            this.copyOnRead = copyOnRead;
        }

        public int getMaxDepth() {
            return maxDepth;
        }

        public void setMaxDepth(int maxDepth) {
            this.maxDepth = maxDepth;
        }

        public char getMaskChar() {
            return maskChar;
        }

        public void setMaskChar(char maskChar) {
            this.maskChar = maskChar;
        }

        public List<String> getIgnorePackages() {
            return ignorePackages;
        }

        public void setIgnorePackages(List<String> ignorePackages) {
            this.ignorePackages = ignorePackages;
        }
    }

    /** 加解密配置。 */
    public static class Crypto {

        private boolean enabled = true;

        /** 默认算法名：SM4CBC。 */
        private String algorithm = "SM4CBC";

        /**
         * 主密钥。Base64 / 十六进制，或任意字符串（将用 SHA-256 派生 32 字节）。
         *
         * <p><b>不要写进提交到仓库的配置文件。</b>生产环境请用环境变量注入，
         * 或实现自定义 {@code KeyProvider} 接入 KMS。</p>
         */
        private String key;

        /** 主密钥版本号。 */
        private String keyVersion = "v1";

        /**
         * 历史密钥，仅用于解密：版本号 → 密钥。
         *
         * <p>密钥轮换时把旧密钥放这里，即可平滑过渡。</p>
         */
        private Map<String, String> legacyKeys = new LinkedHashMap<>();

        /** 加解密失败策略。 */
        private FailStrategy failStrategy = FailStrategy.THROW;
        private FailStrategy decryptFailStrategy;

        public FailStrategy getDecryptFailStrategy() {
            return decryptFailStrategy;
        }

        public void setDecryptFailStrategy(FailStrategy decryptFailStrategy) {
            this.decryptFailStrategy = decryptFailStrategy;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getAlgorithm() {
            return algorithm;
        }

        public void setAlgorithm(String algorithm) {
            this.algorithm = algorithm;
        }

        public String getKey() {
            return key;
        }

        public void setKey(String key) {
            this.key = key;
        }

        public String getKeyVersion() {
            return keyVersion;
        }

        public void setKeyVersion(String keyVersion) {
            this.keyVersion = keyVersion;
        }

        public Map<String, String> getLegacyKeys() {
            return legacyKeys;
        }

        public void setLegacyKeys(Map<String, String> legacyKeys) {
            this.legacyKeys = legacyKeys;
        }

        public FailStrategy getFailStrategy() {
            return failStrategy;
        }

        public void setFailStrategy(FailStrategy failStrategy) {
            this.failStrategy = failStrategy;
        }
    }

    /** MyBatis 集成配置。 */
    public static class Mybatis {
        private String databaseType;

        public String getDatabaseType() {
            return databaseType;
        }

        public void setDatabaseType(String databaseType) {
            this.databaseType = databaseType;
        }


        /** 是否拦截 update 做加密。 */
        private boolean interceptWrite = true;

        /** 精确跳过：statementId 列表。 */
        private List<String> excludeStatements = new ArrayList<>();

        /** 正则跳过：statementId 模式。 */
        private List<String> excludePatterns = new ArrayList<>();

        /** 若不为空，只处理命中的 statementId。 */
        private List<String> includePatterns = new ArrayList<>();

        public boolean isInterceptWrite() {
            return interceptWrite;
        }

        public void setInterceptWrite(boolean interceptWrite) {
            this.interceptWrite = interceptWrite;
        }

        public List<String> getExcludeStatements() {
            return excludeStatements;
        }

        public void setExcludeStatements(List<String> excludeStatements) {
            this.excludeStatements = excludeStatements;
        }

        public List<String> getExcludePatterns() {
            return excludePatterns;
        }

        public void setExcludePatterns(List<String> excludePatterns) {
            this.excludePatterns = excludePatterns;
        }

        public List<String> getIncludePatterns() {
            return includePatterns;
        }

        public void setIncludePatterns(List<String> includePatterns) {
            this.includePatterns = includePatterns;
        }
    }
}

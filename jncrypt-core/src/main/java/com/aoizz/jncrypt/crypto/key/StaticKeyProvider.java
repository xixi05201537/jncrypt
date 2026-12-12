package com.aoizz.jncrypt.crypto.key;

import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.spi.KeyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.UnsupportedEncodingException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 从配置字符串加载的密钥提供者。
 *
 * <p><b>仅用于开发与测试。</b>生产环境请实现 {@link KeyProvider} 接入
 * KMS / Vault / HSM，避免密钥出现在配置文件、环境变量或代码仓库中。</p>
 *
 * <p>支持两种输入：</p>
 * <ul>
 *   <li>Base64 或十六进制，解码后必须是 16/24/32 字节；</li>
 *   <li>任意长度字符串，用 SHA-256 派生出 32 字节密钥。</li>
 * </ul>
 */
public class StaticKeyProvider implements KeyProvider {

    private static final Logger log = LoggerFactory.getLogger(StaticKeyProvider.class);

    private final KeyEntry primary;
    private final Map<String, KeyEntry> byVersion;

    /**
     * @param primaryKey 主密钥（用于加密）
     * @param version    主密钥版本号
     */
    public StaticKeyProvider(String primaryKey, String version) {
        this(primaryKey, version, Collections.emptyMap());
    }

    /**
     * @param primaryKey 主密钥（用于加密）
     * @param version    主密钥版本号
     * @param oldKeys    历史密钥：版本号 → 密钥，仅用于解密
     */
    public StaticKeyProvider(String primaryKey, String version, Map<String, String> oldKeys) {
        if (primaryKey == null || primaryKey.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "未配置加密密钥。请设置 jncrypt.crypto.key，或提供自定义 KeyProvider");
        }
        this.primary = new KeyEntry(version, decode(primaryKey));
        Map<String, KeyEntry> map = new LinkedHashMap<>();
        map.put(primary.version(), primary);
        if (oldKeys != null && !oldKeys.isEmpty()) {
            for (Map.Entry<String, String> e : oldKeys.entrySet()) {
                String v = e.getKey();
                if (map.containsKey(v)) {
                    continue;
                }
                map.put(v, new KeyEntry(v, decode(e.getValue())));
            }
        }
        this.byVersion = Collections.unmodifiableMap(map);

        log.warn("使用配置内密钥（版本 {}）。生产环境请改用 KMS 等外部密钥管理方式", primary.version());
    }

    @Override
    public KeyEntry primary() {
        return primary;
    }

    @Override
    public KeyEntry byVersion(String version) {
        if (version == null) {
            return primary;
        }
        return byVersion.get(version);
    }

    @Override
    public java.util.Collection<KeyEntry> queryKeys() {
        return byVersion.values();
    }

    @Override
    public boolean supportsRotation() {
        return byVersion.size() > 1;
    }

    /** 解析密钥字符串：优先按 hex / base64 解码，失败则用 SHA-256 派生。 */
    static byte[] decode(String raw) {
        String s = raw.trim();
        byte[] decoded = tryHex(s);
        if (decoded == null) {
            decoded = tryBase64(s);
        }
        if (decoded != null && (decoded.length == 16 || decoded.length == 24 || decoded.length == 32)) {
            return decoded;
        }
        return sha256(s);
    }

    private static byte[] tryHex(String s) {
        if (s.length() % 2 != 0) {
            return null;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return null;
            }
        }
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static byte[] tryBase64(String s) {
        try {
            return java.util.Base64.getDecoder().decode(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
        } catch (NoSuchAlgorithmException | UnsupportedEncodingException e) {
            throw new IllegalStateException("无法派生密钥", e);
        }
    }
}

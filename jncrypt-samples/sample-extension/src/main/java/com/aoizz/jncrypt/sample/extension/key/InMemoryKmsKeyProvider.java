package com.aoizz.jncrypt.sample.extension.key;

import com.aoizz.jncrypt.crypto.KeyEntry;
import com.aoizz.jncrypt.spi.KeyProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 【示例 3】自定义密钥来源 —— 模拟从 KMS / Vault / 配置中心取密钥。
 *
 * <p>声明为 Spring Bean 并加 {@code @Primary} 后，会覆盖组件默认的
 * {@code StaticKeyProvider}（它只从配置文件读密钥）。</p>
 *
 * <h3>为什么生产环境必须自定义</h3>
 * <table border="1">
 *   <tr><th>方式</th><th>适用</th><th>风险</th></tr>
 *   <tr><td>配置文件明文</td><td>仅开发</td><td>密钥进入 Git 历史，无法撤销</td></tr>
 *   <tr><td>环境变量</td><td>中小项目</td><td>可能在进程列表/日志里泄漏</td></tr>
 *   <tr><td><b>KMS / Vault / HSM</b></td><td>生产推荐</td><td>需要额外基础设施</td></tr>
 * </table>
 *
 * <h3>密钥轮换的实现要点</h3>
 * <ol>
 *   <li>{@link #primary()} 返回<b>当前</b>用于加密的密钥（示例中是 v2）；</li>
 *   <li>{@link #byVersion(String)} 必须能返回<b>所有历史版本</b>，否则旧数据解不开；</li>
 *   <li>密文前缀里记录了版本号，引擎解密时会用它来调用 {@code byVersion}。</li>
 * </ol>
 *
 * <p>本示例用 Map 模拟 KMS。真实实现应：</p>
 * <ul>
 *   <li>通过 SDK 调用远程接口；</li>
 *   <li>本地缓存密钥（避免每次加解密都走网络）；</li>
 *   <li>缓存设置合理过期时间，并支持主动刷新；</li>
 *   <li>不在日志中打印密钥内容。</li>
 * </ul>
 */
@Component
@Primary
public class InMemoryKmsKeyProvider implements KeyProvider {

    private static final Logger log = LoggerFactory.getLogger(InMemoryKmsKeyProvider.class);

    /** 当前主密钥版本 —— 新数据用它加密。 */
    private volatile String currentVersion = "v2";

    /** 版本 → 密钥。真实场景由 KMS 提供。 */
    private final Map<String, KeyEntry> keys = new ConcurrentHashMap<>();

    public InMemoryKmsKeyProvider() {
        // 模拟从 KMS 拉取到的两版密钥
        keys.put("v1", new KeyEntry("v1", hex("0123456789abcdeffedcba9876543210")));
        keys.put("v2", new KeyEntry("v2", hex("fedcba98765432100123456789abcdef")));

        log.info("模拟 KMS 已加载密钥版本：{}，当前主密钥：{}", keys.keySet(), currentVersion);
    }

    @Override
    public KeyEntry primary() {
        return keys.get(currentVersion);
    }

    @Override
    public java.util.Collection<KeyEntry> queryKeys() {
        return keys.values();
    }

    /**
     * 按版本取密钥，用于解密历史密文。
     *
     * <p>返回 null 会导致解密失败并按 fail-strategy 处理——
     * 因此这里必须覆盖所有仍在库中存在的版本。</p>
     */
    @Override
    public KeyEntry byVersion(String version) {
        if (version == null) {
            return primary();
        }
        KeyEntry entry = keys.get(version);
        if (entry == null) {
            log.error("找不到密钥版本 {}，该版本的密文将无法解密", version);
        }
        return entry;
    }

    @Override
    public boolean supportsRotation() {
        return keys.size() > 1;
    }

    /**
     * 模拟轮换：把某个版本设为主密钥。
     *
     * <p>真实场景由运维在 KMS 侧操作，应用通过配置刷新感知。</p>
     */
    public void promote(String version) {
        if (!keys.containsKey(version)) {
            throw new IllegalArgumentException("未知密钥版本：" + version);
        }
        currentVersion = version;
        log.info("密钥已轮换，当前主密钥：{}", version);
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        }
        return b;
    }
}

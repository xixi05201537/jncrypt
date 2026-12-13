# Jncrypt 设计方案

> 企业级数据安全组件：MyBatis 插件驱动的**透明脱敏**与**透明加解密**
> 目标：业务代码零侵入，引入 starter + 打注解即生效。
>
> **状态**：v0.1 MVP 已实现并通过 41 个测试（含 H2 真实库端到端验证）。
> 实现过程中发现的三个关键问题记录在 §16。

---

## 1. 目标与边界

### 1.1 要做

| 能力 | 用户视角 |
|---|---|
| 脱敏 | 实体类字段打 `@Desensitize(rule = MOBILE)`，查到什么 API 就拿到什么（`138****8000`），DB 里仍是明文 |
| 加密 | 字段打 `@Encrypt`，`insert/update` 后 DB 是密文，`select` 回来是明文，入参对象**保存后依然可用** |
| 国密 | 内置纯 Java SM4（GB/T 32907），零第三方依赖；可选接 BouncyCastle |
| 任意类型 | 任意 POJO / `List<T>` / `Map` / 无泛型集合 / 嵌套多层实体 |
| 可查询 | 等值查询可选确定性加密；不支持范围/排序（见 §10） |
| 零影响 | 加解密异常可按配置原值返回，不炸业务 |
| 可扩展 | 算法、密钥来源、脱敏规则、类型处理器全部 SPI 化 |

### 1.2 明确不做（v1）

- 不做 SQL 解析与改写（不依赖 JSqlParser）。**这是兼容任意 SQL / MP / 多数据源的根本前提**，代价见 §10。
- 不做范围查询、排序、聚合字段上的加密。
- 不做字段级权限（谁能看明文）；只做规则级脱敏。权限归业务/网关。
- 流式查询复用普通查询的参数加密和结果处理。`Cursor` 在 `next()` 时处理，旧版 Executor 没有 `queryCursor` 时不注册该签名。`ResultHandler` 接收处理后的对象，计数与停止操作委托给原上下文。
- 不接管 JDBC 直连（JdbcTemplate 不走）。

---

## 2. 模块结构

```
jncrypt/                                  (parent pom, com.aoizz:jncrypt)
├── jncrypt-core/                         核心：注解 + 引擎 + 拦截器（无 Spring 依赖）
├── jncrypt-spring-boot-starter/          自动装配 + 配置绑定（2.7 / 3.x 双栈）
├── jncrypt-samples/
│   ├── sample-basic/                     H2 + 原生 MyBatis
│   └── sample-plus/                      H2 + MyBatis-Plus，覆盖批量/嵌套/MP Wrapper
└── jncrypt-benchmarks/                   JMH
```

使用方只需要：

```xml
<dependency>
  <groupId>com.aoizz</groupId>
  <artifactId>jncrypt-spring-boot-starter</artifactId>
  <version>1.0.0</version>
</dependency>
```

`jncrypt-core` 不引 Spring，保证可以被非 Spring 环境直接使用（也便于测试）。

依赖底线：

- 编译期：`mybatis` (provided)、`slf4j-api`
- 运行期额外：无（SM4 自带实现）
- 可选：`bcprov-jdk18on`（`<optional>true</optional>`，配置 `algorithm-provider: bc` 时用）

---

## 3. 使用体验（三个层次，逐级下沉）

### 3.1 注解式（默认，覆盖 90%）

```java
@Data
public class User {
    private Long id;

    @Desensitize(rule = DesensitizeRule.CHINESE_NAME)
    private String name;

    @Encrypt                                  // 默认 SM4 / 随机 IV
    private String idCard;

    @Encrypt(query = QueryMode.EQUAL)         // 确定性加密，支持 where id_card = #{idCard}
    private String mobile;

    @Encrypt
    @Desensitize(rule = DesensitizeRule.BANK_CARD)   // 读：先解密再脱敏
    private String bankCard;

    private List<Address> addresses;          // 嵌套：Address 内部字段各自打注解即可
}
```

### 3.2 配置式（第三方实体、Map、无泛型、历史代码）

```yaml
jncrypt:
  field-rules:
    - path: "com.demo.entity.LegacyUser.mobile"
      desensitize: MOBILE
    - path: "*.idCard"                     # 后缀通配，命中任意包下的同名字段
      encrypt: SM4_CBC
```

路径规则与注解**同一条解析链**，优先级：字段注解 > 精确路径 > 通配路径 > 类级默认。

### 3.3 编程式（特殊场景）

```java
// 手动对任意对象图脱敏 / 加解密
Jncrypt.desensitize(user);
Jncrypt.encrypt(user);
Jncrypt.decrypt(user);

// 作用域内生效（例如某个内部接口需要明文）
try (var ignored = JncryptContext.bypassDesensitize()) {
    User raw = userMapper.selectById(1L);
}
```

---

## 4. 核心架构

```
                 ┌──────────────── API / Controller ────────────────┐
                 │          已被脱敏 / 解密的对象（对业务透明）        │
                 └───────────────────────▲─────────────────────────┘
                                         │
                 ┌───────────────────────┴─────────────────────────┐
                 │  Executor 拦截层（MyBatis Plugin）                │
                 │  ├─ WriteInterceptor : update()  → 加密           │
                 │  └─ ReadInterceptor  : query()   → 解密 + 脱敏    │
                 └───────────────────────▲─────────────────────────┘
                                         │
                 ┌───────────────────────┴─────────────────────────┐
                 │  Engine 层                                       │
                 │  ├─ CryptoEngine     : handler 调度 / 失败策略    │
                 │  ├─ DesensitizeEngine: rule 调度 / copy-on-write  │
                 │  └─ ObjectGraphWalker: 任意对象图遍历（环检测）    │
                 └───────────────────────▲─────────────────────────┘
                                         │
                 ┌───────────────────────┴─────────────────────────┐
                 │  Meta 层（启动期构建，运行期 O(depth) 查找）       │
                 │  ├─ MetaCache    : Class -> EntityMeta           │
                 │  ├─ FieldRuleSet : PathTrie 路径规则索引          │
                 │  └─ CipherText    : 密文格式识别 / 版本路由       │
                 └───────────────────────▲─────────────────────────┘
                                         │
                 ┌───────────────────────┴─────────────────────────┐
                 │  SPI 层：Algorithm / KeyProvider / Handler /      │
                 │          FieldRuleProvider / ValueConverter      │
                 └─────────────────────────────────────────────────┘
```

设计原则：**只在对象层工作，不碰 SQL**。所有能力都建立在"遍历 Java 对象图 + 按规则改字段值"上。

---

## 5. 脱敏引擎

### 5.1 规则解析（PathTrie）

启动期把「字段注解 + 配置路径规则」编译成一棵多叉树：

```
root
 └─ user          ─ nth> addresses ─ * ─ mobile   (通配下标)
      ├─ name     -> CHINESE_NAME
      ├─ mobile   -> MOBILE
      └─ addresses -> ELEMENT -> ADDRESS.line1 -> ADDRESS
```

运行期遍历实体时只做 `trie.child(fieldName)`，**不扫描、不反射匹配字符串**，深度 d 的成本是 d 次 HashMap 查询。

`EntityMeta` 缓存 `Field`（`setAccessible(true)` 一次性完成）+ 编译好的 `Function<String,String>` 脱敏函数，避免每次调用走反射。

### 5.2 内置 9 条规则

| 枚举 | 示例 |
|---|---|
| `CHINESE_NAME` | 张三三 → 张** |
| `ID_CARD` | 110101199001011234 → 110101********1234 |
| `MOBILE` | 13812348000 → 138****8000 |
| `FIXED_PHONE` | 01088886666 → 010****6666 |
| `BANK_CARD` | 6222021234567890123 → 6222 **** **** 0123 |
| `EMAIL` | abcdef@qq.com → ab***@qq.com |
| `PASSWORD` | 任意 → ****** |
| `ADDRESS` | 北京市朝阳区xxx → 北京市朝阳区*** |
| `CAR_LICENSE` | 京A12345 → 京A****5 |

外加三个通用型：`RETAIN`（保留首尾 n 位，中间打码，可配置）、`HIDE`（全遮蔽，长度可配）、`CUSTOM`（指定 `DesensitizeHandler` 实现）。

### 5.3 copy-on-write，不动缓存对象

MyBatis 一级缓存默认 `localCacheScope=SESSION`，`Executor.query` 拦截点位于 `CachingExecutor` **外层**——返回值可能就是缓存里的**同一批对象**。原地脱敏会把 `138****8000` 写进缓存，二次查询、同会话其它业务拿到的就是脏数据。

处理方式：**按规则路径裁剪的写时复制**。

- 只有位于「含脱敏规则的路径」上的对象才 `clone`（浅拷贝一份再改）；
- 不含规则的子树直接复用引用，不拷贝；
- 结果：缓存里始终是明文原对象，业务层拿到的是脱敏副本。

配置 `jncrypt.desensitize.copy-on-read: false` 可以关闭（明确知道自己不缓存时，换取零分配）。

### 5.4 递归与环

`ObjectGraphWalker`：

- 深度上限（默认 8，可配），超限跳过；
- `IdentityHashMap` 做已访问集合，防自引用/双向关联死循环；
- 只递归进入「有规则的类 + `Collection` / `Map` / 数组」，其它类型（`Class`、`Lambda`、`Wrapper`…）不深挖——这同时天然规避了 MyBatis-Plus `Wrapper` 内部的 lambda 字段。

---

## 6. 加解密引擎

### 6.1 密文格式（关键设计）

```
ENC$1$SM4CBC$<base64(iv || ciphertext)>
 └─ └─ └────── 算法与版本（密钥轮换 / 算法升级的路由键）
    └──────── 格式版本
```

带来的四个能力：

1. **幂等**：`isCiphertext(v)` 为真则跳过，避免二次加密（TypeHandler + 拦截器叠加时不会翻车）；
2. **密钥轮换**：旧密文用 `v1` 的 key 解，新写入用 `v2` 的 key 加密，可平滑灰度；
3. **历史数据兼容**：读到无前缀的明文 → 原样返回（可选 `rewrite-on-read` 异步回写迁移）；
4. **混合场景兜底**：`Map` 结果无法靠注解判断类型时，可开启"密文特征探测自动解密"。

存储成本告知：SM4-CBC 下 18 位身份证 → IV(16) + CT(32) = 48B → base64 64 字符 + 前缀 ≈ 84 字符。**生产建表时字符串列长度至少给到明文的 4 倍，或直接 `TEXT`**。

### 6.2 SM4 实现

- 默认：内置纯 Java SM4（GB/T 0002-2012 / GB/T 32907），带 **GB/T 32907 附录 A 标准测试向量**的单测，零依赖；
- 可选：BouncyCastle 后端（`jncrypt.crypto.provider: bc`），用于需要 GCM/SM2 或硬件加速的场景；
- 模式：
  - `SM4_CBC`（默认，随机 IV，每行不同）
  - `SM4_GCM`（AEAD，完整性校验，需要 BC）
  - 确定性模式：`iv = HMAC-SM3(key, plaintext)[0..16)`，用于 `QueryMode.EQUAL`。**同明文同密文，等值可查，但泄露相等性**——配置层面显式开启，文档里写清楚风险。

### 6.3 密钥管理

```java
public interface KeyProvider {
    KeyEntry primary();
    KeyEntry byVersion(String version);
    boolean supportsRotation();
}
```

内置实现（按生产适用度排序）：

| 实现 | 密钥来源 | 适用 |
|---|---|---|
| `SpiKeyProvider` | 用户实现 SPI 接阿里云 KMS / Vault / HSM | 生产推荐 |
| `JceksKeyProvider` | JCEKS keystore 文件 | 生产可用 |
| `EnvKeyProvider` | 环境变量 / K8s Secret | 生产可用 |
| `ConfigKeyProvider` | `application.yml` 明文 | **仅开发**，启动打 WARN |

禁止事项（会在文档和启动日志里强调）：密钥不进代码仓库、不写进 `application.yml` 提交、不打印到日志。

### 6.4 失败策略

```yaml
jncrypt:
  crypto:
    fail-strategy: RETURN_ORIGINAL   # RETURN_ORIGINAL | THROW | NULL
```

`RETURN_ORIGINAL` 是默认值，对应"加解密失败不影响业务"。但要打 `ERROR` 日志并计数（暴露 Actuator 指标 `jncrypt.crypto.failures`），否则密钥配错了业务静默跑在明文上——这是最危险的情况，必须有可观测性。

---

## 7. MyBatis 集成：四个必须解对的正确性问题

这一节是整个组件能不能上生产的核心。

### 7.1 写路径：为什么不是深拷贝，而是「快照-加密-恢复」

需求里写"深拷贝设计，新增入库后不改变源对象引用"。深拷贝整个对象图能达成这个目标，但会**打爆主键回填**：

> MyBatis 的 `useGeneratedKeys` 会把自增主键写回**参数对象**。如果传进去的是拷贝，主键回填到拷贝，原对象 `id == null`，业务拿不到新 ID。

正确做法（成本也更低）：

```java
// 伪代码
Object param = invocation.getArgs()[1];

// 1. 遍历对象图，记录所有待加密字段的明文快照（引用即可，String 不可变）
var snapshot = walker.capture(param, cryptoRules);

// 2. 原地写入密文
walker.encryptInPlace(param, cryptoRules);

try {
    return invocation.proceed();       // 主键照常回填到原对象；foreach 批量、动态 SQL 全透明
} finally {
    snapshot.restore();                // 3. 恢复明文，原对象引用与内容都不变
}
```

优点：

- 原对象引用不变，`save` 之后可以继续 `user.getMobile()`；
- 主键回填正常；
- 无对象分配（快照只存 String 引用）；
- 异常路径 `finally` 也恢复。

### 7.2 读路径：解密原地、脱敏拷贝

- **解密**：原地修改，幂等（已解密的值不是密文，`isCiphertext` 判定跳过）。缓存里从此存明文，符合"查询即明文"的语义。
- **脱敏**：拷贝（见 §5.3），缓存保留明文。

如果想彻底避免"明文进缓存"，可切换到 `ResultSetHandler` 拦截点在**入缓存前**处理，代价是拿不到 MappedStatement 以外的上下文：

```yaml
jncrypt.mybatis.read-point: executor   # executor（默认） | resultset
```

### 7.3 拦截签名与顺序

```java
@Intercepts({
    @Signature(type = Executor.class, method = "update",
               args = {MappedStatement.class, Object.class}),
    @Signature(type = Executor.class, method = "query",
               args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class})
})
public class JncryptWriteInterceptor implements Interceptor { ... }
```

要点：

1. **只拦截 4 参数的 `query`**。`CachingExecutor.query(4)` 内部转调 6 参数版本是在真实 target 上直接调用，不会二次穿过代理，所以不存在"脱敏两次"。反过来，如果同时注册 4 参和 6 参两个签名，未命中缓存时会各执行一次——**不要这么写**。
2. 拦截点位于 `CachingExecutor` **外层**，因此**缓存命中的结果也会被处理**（这正是必须做 copy-on-write 的原因）。
3. **拦截器顺序**：MyBatis 的 `Plugin.wrap` 是嵌套代理，**后注册的在最外层、最先执行**。与分页插件、MP 的租户/数据权限插件共存时，必须验证相对顺序；用 `@Order` 控制 Bean 注册顺序，并在集成测试里锁定。
4. **不要拦截 `StatementHandler`**：那里拿到的是 `BoundSql` 和参数表，改它意味着改 SQL 与 `foreach` 展开后的参数列表，动态 SQL、批量、分页都会跟着坏。

### 7.4 参数形态全覆盖

`ObjectGraphWalker` 必须吃下这些形态（集成测试逐个覆盖）：

| 形态 | 说明 |
|---|---|
| 单个 POJO | 常规 |
| `List` / 数组 / 可变参数 | `foreach` 批量插入 |
| `Map`（含 `@Param` 的 `ParamMap`） | 多参数方法 |
| MP 的 `ParamMap{ et, ew }` | 递归进入 `et`，跳过 `ew`（`Wrapper` 在黑名单里） |
| 嵌套实体 + 循环引用 | `IdentityHashMap` 保证不死循环 |
| `IPage` / `Page` | 只处理其 `records` 里的元素 |

---

## 8. 类型处理器（TypeHandler 方案）

与注解方案**二选一**，为不想改实体、只改 mapper XML 的团队提供：

```xml
<result column="id_card" property="idCard" typeHandler="com.aoizz.jncrypt.EncryptStringTypeHandler"/>
```

```java
@MappedTypes(String.class)
@MappedJdbcTypes(JdbcType.VARCHAR)
public class EncryptStringTypeHandler extends AbstractCryptTypeHandler<String> { ... }
```

坑位（文档必须写）：

- `String` 有 MyBatis 内置 handler，**不会**被 `type-handlers-package` 自动替换，必须显式声明或用 `@MappedJdbcTypes` 限定；
- 同一字段同时有 `@Encrypt` 和 TypeHandler → 双重加密。防御：密文前缀 `isCiphertext` 判定直接短路，且启动期扫描 `EntityMeta` 与 `Configuration` 的 `TypeHandlerRegistry` 做冲突告警；
- TypeHandler 会作用于 `where` 条件里的参数（这是优点：等值查询自动可用），但也意味着 `like` 条件的参数会被整体加密——行为要在文档里说清楚。

---

## 9. 可查询性：现实取舍

这是所有加密组件的生死线，必须诚实。

| 需求 | v1 支持 | 方案 | 代价 |
|---|---|---|---|
| 等值 `where mobile = ?` | ✅ | `@Encrypt(query = EQUAL)` 确定性加密 | 泄露相等性/频率分布 |
| 唯一索引 | ✅ | 同上 | 同上 |
| 前缀模糊 `like '138%'` | ❌ v2 | n-gram 分词加密 + 影子 token 列，需 SQL 改写 | 需要 JSqlParser，兼容性下降；存储膨胀 |
| 范围 / 排序 / 聚合 | ❌ | 不支持 | 密文无序 |
| 分组统计 | ❌ | 用明文影子列（做权限隔离）或离线 | — |

建议给用户的迁移路径：**手机号/身份证这类要按它查的字段用确定性加密；备注、地址这类只读的用随机 IV；既要模糊查又要安全的做"密文列 + 明文索引列 + 列级权限"。**

---

## 10. 扩展点 SPI

```java
public interface CryptoAlgorithm {           // 算法
    String name();
    byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv);
    byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv);
    int ivLength();
    boolean deterministic();
}

public interface KeyProvider { ... }         // §6.3
public interface KeyResolver {               // 多数据源 / 多租户选 key
    String resolve(MappedStatement ms, Object param);
}
public interface DesensitizeHandler {        // 自定义脱敏
    String mask(String plain, DesensitizeMeta meta);
}
public interface FieldRuleProvider {         // 动态规则（如从 DB / 配置中心加载）
    Collection<FieldRule> rules();
}
public interface ValueConverter {            // String <-> 任意类型（Long/Date/enum）
    boolean supports(Class<?> type);
    String toString(Object v);
    Object toObject(String s, Class<?> type);
}
public interface CryptoAuditListener {       // 审计：谁、何时、解密了哪些字段
    void onAccess(AccessEvent e);
}
```

`CryptoAuditListener` 默认不开启（性能）；企业版/合规场景可由业务接上——这是"企业级"和多数组件的差距所在。

---

## 11. 配置项总览

```yaml
jncrypt:
  enabled: true

  desensitize:
    enabled: true
    copy-on-read: true            # §5.3
    max-depth: 8
    mask-char: "*"
    fail-on-error: false
    ignore-packages:              # 不递归进入的包
      - java.
      - javax.
      - org.springframework.
      - com.baomidou.mybatisplus.core.conditions.

  crypto:
    enabled: true
    algorithm: SM4_CBC            # SM4_CBC | SM4_GCM | AES_GCM | CUSTOM
    provider: builtin             # builtin | bc
    key: ${JNCRYPT_KEY:}          # base64 / hex，32 字节
    key-version: v1
    fail-strategy: RETURN_ORIGINAL
    rewrite-on-read: false        # 读到明文时异步回写密文（迁移用）
    external-type-handler: true

  mybatis:
    read-point: executor          # executor | resultset
    intercept-write: true
    exclude-statements: []        # 全限定 statementId，跳过

  field-rules: []                 # §3.2

management:
  endpoints:
    web:
      exposure:
        include: jncrypt          # 指标 + 健康检查（密钥是否可用）
```

---

## 12. 兼容矩阵

| Spring Boot | JDK | MyBatis | MyBatis-Plus | starter 形态 |
|---|---|---|---|---|
| 2.7.x | 8 / 11 / 17 | 3.5.x | 3.5.x | `jncrypt-spring-boot-starter`（javax） |
| 3.2.x+ | 17 / 21 | 3.5.13+ | 3.5.7+ | `jncrypt-spring-boot3-starter`（jakarta） |

用 `spring-boot-configuration-processor` 生成配置元数据，IDEA 里能补全。

---

## 13. 测试与验收

组件类项目，**"看起来能用"和"真的能用"差得很远**。验收标准按优先级：

### 13.1 数据正确性（最高优先级）

```
插入 User(idCard=110101199001011234)
  ├─ 断言：原对象 user.getIdCard() 仍是明文（快照恢复生效）
  ├─ 断言：user.getId() 已被回填（主键回填未被破坏）
  ├─ 直连 JDBC 查 DB → 断言列值是 ENC$... 开头的密文，且能 base64 解码
  └─ selectById → 断言返回明文
```

- 对 `List` 批量、`Map` 参数、嵌套实体、MP `Wrapper` 各跑一遍；
- **缓存语义测试**：同一 `SqlSession` 连续两次 `selectById`，第二次不得二次脱敏、不得泄露未脱敏值；
- **双向脱敏/解密顺序**：同字段 `@Encrypt + @Desensitize`，断言读到的是"解密后再脱敏"的结果。

### 13.2 安全正确性

- SM4 标准测试向量（GB/T 32907 附录 A）；
- 随机 IV：同明文两次加密密文不同；
- 确定性模式：同明文两次加密密文相同；
- 密钥轮换：v1 密文在 v2 为主密钥时仍可解；
- 篡改密文 / 错误前缀 → 按 `fail-strategy` 行为正确。

### 13.3 性能

JMH：单对象处理 p99、1000 行列表的额外开销。目标 < 5% 总耗时增幅，超过就要回到 `EntityMeta` 缓存优化。

### 13.4 兼容回归

一个 matrix job：SB 2.7 / SB 3.3 × MyBatis 原生 / MP，跑同一套用例。

---

## 14. 路线图

| 版本 | 内容 | 周期（估） |
|---|---|---|
| **v0.1 MVP** | core 骨架、9 条脱敏规则、SM4-CBC 内置实现、读写拦截器（快照-恢复 + copy-on-write）、starter 自动装配、H2 集成测试 | 2 周 |
| **v0.2** | TypeHandler 方案、MyBatis-Plus 全场景验证、嵌套/Map/无泛型、密钥轮换、配置式路径规则、日志脱敏 Layout | 1.5 周 |
| **v0.3** | 确定性加密 + 等值查询、`@Encrypt` 与 `@Desensitize` 组合、Actuator 指标与健康检查、JMH 基准 | 1 周 |
| **v0.4** | 示例工程、文档站、Spring Boot 3 双栈、SPI 文档 | 1 周 |
| **v1.0** | 模糊查询（SQL 改写，独立可选模块）、审计 SPI、KMS 接入示例 | — |

---

## 15. 风险与取舍（写给自己看）

1. **明文驻留内存**。解密后的对象在堆里是明文，`toString()` 会打到日志、`ObjectMapper` 会序列化。缓解：提供 `SensitiveLogMasker` + 可选 Jackson `@JsonSerialize(using=...)`；但**必须承认这不是"内存安全"方案，是"存储安全"方案**。
2. **确定性加密的泄露面**。等值可查 = 相等性泄露。文档必须显式警告，不能包装成"安全加密"。
3. **缓存与拦截点的耦合**。`read-point` 两种模式的行为差异要在文档里写成表格，否则用户排查问题会疯掉。
4. **与其它插件抢拦截器顺序**。分页、MP 租户、数据权限、慢 SQL 插件都在 `Executor` 或 `StatementHandler` 上。必须在 README 里给出顺序建议，并提供一个"启动时打印拦截器链"的 DEBUG 能力。
5. **"零影响"是双刃剑**。加解密失败静默返回原值，密钥错了会在生产上**明文存库且无人察觉**。必须有指标 + 启动自检（用一个固定向量试加解密一遍，失败直接 fail-fast）。
6. **和 mybatis-mate 的差异**。对方是 MP 生态、注解加解密能力成熟。我们的差异点是：不绑定 MP、任意类型/嵌套/无泛型、TypeHandler 与拦截器双方案、零依赖国密实现。**不要硬碰"MP 专用"这个定位**。
7. **列宽与索引**。上线前必须给用户一个"字段膨胀估算"工具/清单，否则加完密文第一张表就 `Data too long`。

---

## 16. 实现过程中发现的三个真实问题

这三条都已修复并有测试保护，记下来是因为它们都属于「设计文档里写了、但实现时仍会踩」的类型。

### 16.1 `HmacSM3` 在标准 JDK 上不存在

原设计写的是用 `Mac.getInstance("HmacSM3")` 派生确定性 IV。**标准 JDK（含 17）不提供 SM3 Provider**——多数发行版只有装了 BouncyCastle 才可用。

后果非常隐蔽：确定性加密抛 `NoSuchAlgorithmException` → `RETURN_ORIGINAL` 兜住 → **字段以明文入库，只留一条 WARN 日志**，接口表现完全正常。

修复：改为自实现 SM3（GB/T 32905，带标准向量测试）与 HMAC 构造，零依赖。

教训：**任何依赖「JDK 自带某国密算法」的假设都是错的**，SM2/SM3/SM4 国内 JDK 普遍不内置。

### 16.2 密钥长度必须归一化

`StaticKeyProvider` 对非 16/24/32 字节的密钥做 SHA-256 派生，得到 32 字节；但 SM4 严格要求 16 字节。首次跑示例就崩在 `SM4 密钥必须为 16 字节，实际 32`。

修复：`CryptoAlgorithm` 增加 `keyLength()`，引擎负责把任意长度密钥归一化（长了截取 SM3 前 n 字节，短了用 SM3 扩展推导）。用户不必精确配置 16 字节密钥。

### 16.3 `@Param` 裸标量参数不会被加密

`where search_key = #{key}` 中 `key` 是裸 `String` 参数，对象图遍历按标量直接跳过——**明文去比对密文，永远查不到**。

修复分三层：

1. 参数名等于字段名 → 直配；
2. 否则从原始 SQL 解析 `列名 = #{参数名}`，得到列名后按「去下划线、转小写」匹配字段（`search_key` ↔ `searchKey`）；
3. 原始 SQL 拿不到时（如动态 SQL），从 `BoundSql` 收集 `col = ?` 的列名，与 `ParameterMapping` 按顺序配对。

注意第 2 步需要**反射读取 Mapper 接口上的注解原文**——`getBoundSql()` 会先把 `#{x}` 换成 `?`，拿到的文本已经丢了参数名。这是个容易被忽略的细节。

### 16.4 解密失败时把密文交给业务层是错的（真实环境发现）

MVP 阶段 `decryptInPlace` 的写法是「解密失败就跳过」，结果密文原样留在对象里。单测覆盖不到这个问题，因为单测只断言「不崩溃」。

**在真实 MySQL 环境跑起来才暴露**：一条密文被改坏后，接口返回了

```json
{"idCard":"ENC$1$******************************************************AAAA"}
```

密文被当作明文，又被 `@Desensitize` 二次处理，得到一个既不是明文也不是完整密文的值。业务排查时无法判断这是数据损坏、密钥错误还是组件 bug。

修复：解密失败统一置 `null`，并记录明确的 ERROR 日志与失败计数。业务层拿到 null 能立刻意识到字段不可用。

**教训：单测验证「不崩溃」远不够，必须验证「不崩溃之后返回了什么」。** 这个场景现在有专门的测试锁定。

### 16.5 静态内部类被整体排除（MP 兼容性测试发现）

`MetaResolver.shouldIgnore` 原本写了：

```java
if (type.isSynthetic() || type.isAnonymousClass() || type.isLocalClass()
        || type.isMemberClass()) {
    return true;
}
```

`isMemberClass()` 覆盖**所有**嵌套类，包括 `static class`。后果是：用户把实体或 DTO 写成静态内部类时，`resolve()` 返回 null，**加密与脱敏全部静默失效**——不报错、不告警，数据以明文落库。

这不是边缘场景：DTO、测试实体、枚举内的辅助类都常这么写。MP 兼容性测试正是因为把测试实体写成静态嵌套类才暴露出来。

修复：只排除**非静态**内部类（它们需要外部实例，无法安全实例化）；静态嵌套类有隐式无参构造，完全可反射构造，必须支持。

> 这类 bug 的共同特征是「静默失效」。约定：凡是会让功能整体失效的判断，都要有对应测试，且测试必须写成用户可能采用的形态（嵌套类、内部类、泛型擦除后的集合等）。

### 16.6 MyBatis-Plus Wrapper 有三条完全不同的路径

原设计假设「查询参数是 Map 里的标量，按参数名匹配字段」即可覆盖查询条件。MP 打破了这个假设，而且**一条 wrapper 有三种形态，参数存放位置完全不同**：

| 形态 | 生成的 SQL | 参数在哪 |
|---|---|---|
| `qw.eq("account_no", v)` | `account_no = #{ew.paramNameValuePairs.MPGENVAL1}` | `Wrapper.paramNameValuePairs`，键是自动生成的 `MPGENVAL1` |
| `new QueryWrapper<>(entity)` | 条件由 MP 内部依 entity **动态生成** | `paramNameValuePairs` 是**空的**，值在 entity 字段上 |
| `qw.in("account_no", list)` | 多个 `MPGENVAL*` | 同上，但一次多个键 |

对形态 1，靠参数名匹配完全无效（`MPGENVAL1` 与 `accountNo` 毫无关系），必须从 `getSqlSegment()` 反推「参数键 → 列名」。对形态 2，连 SQL 片段都是空的，只能直接改 entity 上的字段值——正好复用写路径的「加密-恢复」机制。

实现放在 `MybatisPlusWrapperSupport`，**全程反射访问 MP 内部结构，不引编译期依赖**：组件必须能在没有 MP 的项目里正常工作，也不能绑死某个 MP 版本。反射失败时优雅降级。

> 教训：**「不解析 SQL」这个架构决策能避开改写 SQL 的风险，但不能避开「理解参数是怎么放进去的」**。MP 把参数藏进了它自己的数据结构里，这一点必须专门适配。

### 16.7 一个「以为有风险、实测没问题」的结论

设计阶段判断「`Intercepts`/`Plugin` API 在 3.4→3.5 有变化，需要单独验证」。实测下来这个担心是多余的：

从 **MyBatis 3.2.8 到 3.5.19**（跨 7 个大版本），`Interceptor`、`Invocation`、`Plugin`、`Executor.update`、`Executor.query(4参)` 的方法签名完全一致，本组件的拦截点在整段区间都稳定工作。

教训反过来记：**「需要验证」的判断要真的去验证，而不是凭印象写进文档**。凭印象会让人以为支持面很窄，实际支持的版本范围比预期宽得多。

### 16.8 确定性加密与历史明文数据的真实边界

真实 MySQL 环境测试时踩到一个语义问题：库里已有一条明文 `account_no='LEGACY-001'`，用 `eq("account_no", "LEGACY-001")` 查询返回 0 条。

原因不是 bug，是确定性加密的固有语义：**拦截器会把查询条件加密成密文，而库里那条还是明文，密文永远不等于明文**。

这意味着历史数据迁移不能指望"条件查询自动兼容"。可用的路径只有三条：

1. **双写**：明文列 + 密文列并存，查询走明文列，读值走密文列，迁移完成后再删明文列；
2. **离线刷数**：停机脚本把存量明文批量加密；
3. **按主键读**：读路径不受影响（明文不会被当成密文解密），只有条件查询受影响。

这一点必须写进使用方文档，否则他们会在迁移时卡住，且症状很隐蔽——查询"就是查不到"，没有任何报错。

### 16.9 由此确立的强制要求：启动自检

上面三个问题里有两个的共同特征是「异常被 `RETURN_ORIGINAL` 吞掉，系统静默以明文运行」。

因此**启动自检从「建议」升级为「强制」**：`CryptoEngine.selfCheck()` 在 Bean 初始化时用固定向量跑一遍加解密与确定性加密，任何一步失败直接抛异常阻止启动。并且自检**刻意绕开失败策略**（直接调算法层），否则自检本身也会被吞掉而误判通过。

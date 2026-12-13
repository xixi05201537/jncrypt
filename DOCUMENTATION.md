# Jncrypt 使用文档

> MyBatis / MyBatis-Plus 加解密与脱敏，Spring Data JPA 字段转换
>
> 版本：`0.2.0`　|　JDK 8+　|　Spring Boot 2.7 / 3.x

---

## 目录

**[按场景运行完整示例](EXAMPLES.md)**：每节附运行命令、完整源码和断言。首次使用请从 [H2 读写](EXAMPLES.md#第一次运行) 开始。MySQL 测试会清表示例数据，请先[准备独立数据库](EXAMPLES.md#独立数据库准备)。

常用入口：[JPA 转换器](#jpa-字段转换器) · [流式查询](#流式查询) · [扩展算法](#扩展加密算法) · [密钥轮换](EXAMPLES.md#密钥与异常) · [自定义 SPI](EXAMPLES.md#扩展接口)

1. [快速开始](#1-快速开始)
2. [介绍](#2-介绍)
3. [数据加解密](#3-数据加解密)
4. [数据脱敏](#4-数据脱敏)
5. [架构设计](#5-架构设计)
6. [API 文档](#6-api-文档)

---

# 1. 快速开始

## 1.1 引入依赖

```xml
<dependency>
    <groupId>com.aoizz</groupId>
    <artifactId>jncrypt-spring-boot-starter</artifactId>
    <version>0.2.0</version>
</dependency>
```

**不需要**任何额外的配置类、`@Bean` 定义或初始化代码。

组件依赖说明：

| 依赖 | 是否必需 | 说明 |
|---|---|---|
| `mybatis` / `mybatis-plus` | 必需 | 由使用方提供，组件不传递 |
| `spring-boot-starter` | 必需 | starter 模块自带 |
| BouncyCastle | **不需要** | SM4 / SM3 为纯 Java 实现 |

## 1.2 配置密钥

```yaml
jncrypt:
  crypto:
    key: ${JNCRYPT_KEY}
```

密钥支持多种格式，会自动派生到算法要求的长度：

```yaml
key: "0123456789abcdeffedcba9876543210"   # 十六进制（32 字符 → 16 字节）
key: "q83vASNFZ4mrze8="                  # Base64
key: "my-secret-passphrase"              # 任意字符串 → SHA-256 派生
```

> ⚠️ **不要把密钥写进提交到 Git 的配置文件。** 用环境变量、配置中心或自定义 `KeyProvider`。

**如果未配置密钥**，应用启动会直接失败并提示：

```
未配置 jncrypt.crypto.key。请通过环境变量或配置中心注入密钥：
jncrypt.crypto.key=${JNCRYPT_KEY}
```

这是有意设计的——避免应用在无密钥状态下启动，导致数据以明文写入。

## 1.3 在实体上打注解

```java
public class User {
    private Long id;

    // 只脱敏：库里存明文，接口返回 138****8000
    @Desensitize(rule = DesensitizeRule.MOBILE)
    private String mobile;

    // 加密 + 脱敏：库里存密文，接口返回 110101********1234
    @Encrypt
    @Desensitize(rule = DesensitizeRule.ID_CARD)
    private String idCard;

    // 确定性加密：支持 where account_no = ?
    @Encrypt(query = QueryMode.EQUAL)
    private String accountNo;
}
```

## 1.4 业务代码零改动

```java
// 插入：数据库存入密文，方法返回后 user 对象仍是明文
userMapper.insert(user);

// user.getId()      主键已回填
// user.getIdCard()  仍是完整明文，可以继续使用这个对象

// 查询：自动解密 + 脱敏
User loaded = userMapper.selectById(user.getId());
loaded.getMobile();   // "138****8000"
loaded.getIdCard();   // "110101********1234"
```

## 1.5 验证是否生效

**最关键的一步：绕过 MyBatis，直接查数据库确认存的是密文。**

```java
@Autowired
private JdbcTemplate jdbc;      // 直连，不经过拦截器

String raw = jdbc.queryForObject(
    "SELECT id_card FROM t_user WHERE id = ?", String.class, userId);

assertTrue(raw.startsWith("ENC$"));     // ✅ 是密文
assertNotEquals("110101199001011234", raw);  // ✅ 不是明文
```

只看接口返回是**不够的**——业务层看到明文是设计目标，不代表数据库安全。

## 1.6 启动自检

组件在 Bean 初始化时会自动执行加解密自检。密钥配错、算法不可用等情况会在**启动阶段**抛出异常：

```
Jncrypt 启动自检失败（模式 随机）：
加解密链路不可用，请检查 jncrypt.crypto.key 与算法配置。
```

自检绕开了 `fail-strategy`，直接调用算法层——否则异常会被 `RETURN_ORIGINAL` 吞掉，导致自检本身误判为通过。

---

# 2. 介绍

## 2.1 它解决什么问题

企业系统里，「敏感数据需要加密/脱敏」和「业务代码要干净」往往冲突：

```java
// 没有组件时的典型写法
public void save(User user) {
    user.setIdCard(Sm4Util.encrypt(user.getIdCard()));   // 手动加密
    user.setMobile(mask(user.getMobile()));               // 手动脱敏
    mapper.insert(user);
    user.setIdCard(Sm4Util.decrypt(user.getIdCard()));    // 手动还原
}

public User find(Long id) {
    User u = mapper.selectById(id);
    u.setIdCard(Sm4Util.decrypt(u.getIdCard()));          // 手动解密
    u.setMobile(mask(u.getMobile()));                     // 手动脱敏
    return u;
}
```

问题：

- **每一处**读写都要记得处理，漏一处就泄露数据或写入明文；
- 加密后无法查询（`where id_card = ?` 传明文查不到密文）；
- `save` 之后对象被加密，后续代码拿到的是密文，容易出错；
- 批量、嵌套、Map 等场景要写大量重复代码。

**Jncrypt 的做法：把这件事下沉到 MyBatis 插件层。**

```java
@Encrypt
@Desensitize(rule = DesensitizeRule.ID_CARD)
private String idCard;
```

业务代码回到最干净的状态，安全策略由注解声明。

## 2.2 核心能力

| 能力 | 说明 |
|---|---|
| **透明加解密** | 入库加密、出库解密，业务代码无感知 |
| **透明脱敏** | 查询结果按规则脱敏，数据库保持明文 |
| **可组合** | 同一字段可同时加密与脱敏，顺序为「先解密、后脱敏」 |
| **任意类型** | 实体、List、Map、数组、无泛型集合、多层嵌套、循环引用 |
| **确定性加密** | 可选，支持等值查询与唯一索引 |
| **国密 SM4** | 纯 Java 实现，零依赖 |
| **失败不炸业务** | 可配置的失败策略，配合启动自检与指标 |
| **全 SPI 可扩展** | 算法、密钥来源、脱敏规则、类型处理器 |

## 2.3 设计原则

### 只在对象层工作，不解析 SQL

所有能力建立在「遍历 Java 对象图 + 按规则改字段值」上，不依赖 SQL 解析器、不拼接 SQL。

**好处：** 兼容任意 SQL、MyBatis-Plus Wrapper、多数据源、分页插件，不会因为 SQL 形态变化而失效。

**代价：** 无法实现范围查询、排序、聚合（见 [3.6 查询能力边界](#36-查询能力边界)）。

### 不改变源对象引用

写路径用「快照—加密—恢复」而非深拷贝：

```
记录明文快照 → 原地写密文 → 执行 SQL → finally 恢复明文
```

这保证了：

- 源对象引用不变，`save` 之后可以继续用；
- MyBatis 的 `useGeneratedKeys` 能把主键回填到**原对象**；
- 不需要复制整个对象图。

### 读路径对缓存友好

MyBatis 一级缓存默认是 `SESSION` 作用域，而拦截点在 `CachingExecutor` 外层——返回的对象可能就是缓存里那一份。

- **解密**原地进行（幂等，缓存里存明文符合"查询即明文"语义）；
- **脱敏**写时复制（缓存保留明文，业务拿到副本）。

## 2.4 与类似方案的区别

| 维度 | 说明 |
|---|---|
| **不绑定 MyBatis-Plus** | 原生 MyBatis 与 MP 都能用 |
| **零运行时依赖** | SM4/SM3 自实现，不引 BouncyCastle |
| **注解与 TypeHandler 双方案** | 能改实体用注解，不能改实体用 TypeHandler |
| **完整测试矩阵** | JDK 8–26 × MyBatis 3.2.8–3.5.19 × MP 3.5.5–3.5.17 × MySQL/PG |

---

# 3. 数据加解密

## 3.1 基本用法

```java
@Encrypt
private String idCard;
```

| 阶段 | 行为 |
|---|---|
| `insert` / `update` | 字段值加密后写入数据库，随后恢复明文 |
| `select` | 密文解密为明文 |

## 3.2 密文格式

```
ENC$1$SM4CBC$v1$q83vASNFZ4mrze8BI0VniavN7w==
 │   │  │      │  └─ base64(IV || ciphertext)
 │   │  │      └──── 密钥版本
 │   │  └─────────── 算法名
 │   └────────────── 格式版本
 └────────────────── 固定前缀
```

这个前缀带来四个能力：

1. **幂等** —— 已加密的值直接跳过，TypeHandler 与拦截器叠加时不会二次加密；
2. **密钥轮换** —— 按版本路由解密，新旧密文可共存；
3. **历史兼容** —— 读到无前缀的明文原样返回，支持渐进迁移；
4. **算法路由** —— 解密时按前缀自动选择算法，调用方无需指定。

## 3.3 内置算法

| 算法 | 名称 | IV | 等值查询 | 完整性校验 |
|---|---|---|---|---|
| SM4-CBC | `SM4CBC` | 随机 | ❌ | ❌ |
| SM4 确定性 | `SM4DET` | 明文派生 | ✅ | ❌ |
| AES-256-GCM | `AESGCM` | 随机 | ❌ | ✅ |

### SM4CBC（默认）

- 国密标准算法，CBC 模式，PKCS#7 填充；
- 随机 IV，**同一明文每次加密得到不同密文**；
- 不带完整性校验，密文被篡改会解出乱码或抛填充异常。

### SM4DET（确定性）

- IV 由 `HMAC-SM3(key, plaintext)` 派生，同一明文恒得同一密文；
- 用于需要按字段查询的场景；
- **代价：泄露相等性**——相同手机号在库里是相同密文，攻击者解不出明文，但能看出「这两个是同一人」。

### 扩展加密算法

Starter 自动注册当前 JCE 支持的预设。非 Spring 项目可将 `BuiltinAlgorithms.create()` 返回的映射传给 `CryptoEngine`。使用 `engine.registeredAlgorithms()` 查看实际可用名称。若环境缺少实现，可在应用中添加以下依赖，组件不修改 JVM 全局 Provider 列表：

```xml
<dependency>
    <groupId>org.bouncycastle</groupId>
    <artifactId>bcprov-jdk18on</artifactId>
    <version>1.87</version>
</dependency>
```

| 预设 | 工作密钥位数 | 等值查询 |
|---|---|---|
| `AES128GCM`、`AES192GCM` | 128、192 | 否 |
| `CHACHA20POLY1305`、`AESCCM` | 256 | 否 |
| `AESGCMSIV` | 256 | 支持，需显式指定 EQUAL |
| `SM4GCM`、`SM4CCM`、`SEEDGCM` | 128 | 否 |
| `CAMELLIAGCM`、`ARIAGCM`、`TWOFISHGCM` | 256 | 否 |

```java
@Encrypt(algorithm = "SM4GCM")
private String address;

@Encrypt(algorithm = "AESGCMSIV", query = QueryMode.EQUAL)
private String accountNo;
```

新增预设使用 12 字节 IV 和 16 字节认证标签，工作密钥由归一化密钥经 HMAC-SM3 按算法名分开派生。EQUAL 会暴露重复值；其他新增预设拒绝 EQUAL。指定未注册的新预设会在加密前报错，不回退明文。生产环境建议将失败策略设为 `THROW`。旧密文仍按原算法读取，切换可查询字段前需迁移历史数据，并保留旧算法依赖及密钥。

### AESGCM

- AES-256-GCM，带 128 位认证标签；
- 密文被篡改会抛异常，而不是解出乱码；
- 非国密场景的选择。

### 指定算法

```java
@Encrypt                                    // 用全局默认
private String a;

@Encrypt(algorithm = "AESGCM")              // 指定算法
private String b;
```

全局默认：

```yaml
jncrypt:
  crypto:
    algorithm: SM4CBC     # SM4CBC | SM4DET | AESGCM | 自定义
```

## 3.4 确定性加密与查询

```java
@Encrypt(query = QueryMode.EQUAL)
private String accountNo;
```

```java
// 传明文查询，拦截器会加密后再比对
@Select("SELECT * FROM t_user WHERE account_no = #{accountNo}")
User selectByAccountNo(@Param("accountNo") String accountNo);
```

也可以直接建唯一索引：

```sql
UNIQUE KEY uk_account_no (account_no)
```

> 因为同一明文恒得同一密文，密文列上的唯一约束才能真正生效。

### 风险提示

确定性加密**泄露相等性与频率分布**：

- 能看出两条记录是不是同一个值；
- 可以通过频率分析推测常见值（例如哪个手机号出现最多）。

只在**必须按它查询或建唯一索引**时使用。纯展示字段用随机 IV。

## 3.5 失败策略

```yaml
jncrypt:
  crypto:
    fail-strategy: THROW
    decrypt-fail-strategy: 'NULL'
  desensitize:
    fail-strategy: THROW
```

| 策略 | 行为 | 适用 |
|---|---|---|
| `RETURN_ORIGINAL` | 返回原值，记录错误 | 显式允许明文降级 |
| `THROW` | 抛出异常，立即暴露问题 | 合规要求严格 |
| `NULL` | 返回 null | 业务能处理空值 |

### 关于 RETURN_ORIGINAL 的风险

它的设计目的是「密钥临时异常时不炸业务」，但同样意味着**密钥永久配错时，系统会静默以明文读写**。

两道防线：

1. **启动自检** —— 密钥错误会导致启动失败，不会上线；
2. **失败计数** —— 运行期失败可接入监控：

```java
@Autowired
private CryptoEngine cryptoEngine;

cryptoEngine.encryptFailures();   // 累计加密失败次数
cryptoEngine.decryptFailures();   // 累计解密失败次数
```

### 解密失败策略

有一个容易忽略的细节：如果解密失败后原样返回密文，上层可能把它当正常值继续处理——例如同时带 `@Desensitize` 的字段会把 `ENC$1$...` 当明文再脱敏一次，得到一个既不是明文也不是完整密文的四不像值。

加密与脱敏默认 THROW。解密默认继承加密策略，可用 decrypt-fail-strategy 覆盖。THROW 会抛出异常，其他策略下实体字段置空。直接调用引擎时 RETURN_ORIGINAL 返回输入密文。脱敏失败时 RETURN_ORIGINAL 返回明文，'NULL' 将失败字段置空。YAML 中 'NULL' 必须加引号。

## 3.6 查询能力边界

| 需求 | 支持 | 做法 |
|---|---|---|
| 主键查询 | ✅ | 默认 |
| 明文脱敏字段的任意条件 | ✅ | 默认 |
| 加密字段等值查询 | ✅ | `@Encrypt(query = QueryMode.EQUAL)` |
| 加密字段唯一索引 | ✅ | 同上 |
| 加密字段模糊查询 `like` | ❌ | 改为不加密只脱敏 |
| 加密字段范围查询 / 排序 | ❌ | 密文无序 |
| 随机加密字段的条件查询 | ❌ | 每次密文不同，无法匹配 |

### 字段选型建议

```
这个字段需要按它查询吗？
├─ 需要等值查 / 建唯一索引  → @Encrypt(query = EQUAL)
├─ 只需要模糊查             → 不加密，只 @Desensitize
└─ 只读不查                 → @Encrypt（随机 IV，安全性更好）
```

## 3.7 密钥管理

### 密钥轮换

```yaml
jncrypt:
  crypto:
    key: ${NEW_KEY}
    key-version: v2
    legacy-keys:
      v1: ${OLD_KEY}      # 旧版本仅用于解密
```

- 新数据用 `v2` 加密；
- `v1` 的旧密文仍可正常解密；
- 跨版本查询用 `CryptoEngine.encryptForEquality(plain, algorithm)` 配合 IN 参数绑定，普通等号只查主版本。自定义密钥提供者须实现 queryKeys()。
- 全部迁移完成后可移除 `legacy-keys`。

### 生产环境：自定义 KeyProvider

配置文件里的密钥只适合开发。生产应接入 KMS / Vault / HSM：

```java
@Component
public class KmsKeyProvider implements KeyProvider {

    private final Map<String, KeyEntry> cache = new ConcurrentHashMap<>();

    @Override
    public KeyEntry primary() {
        return cache.computeIfAbsent("v2", v -> fetchFromKms(v));
    }

    @Override
    public KeyEntry byVersion(String version) {
        return cache.computeIfAbsent(version, this::fetchFromKms);
    }

    @Override
    public boolean supportsRotation() {
        return true;
    }

    private KeyEntry fetchFromKms(String version) {
        byte[] key = yourKmsClient.fetchKey("jncrypt-" + version);
        return new KeyEntry(version, key);
    }
}
```

注册为 Bean 后会自动覆盖默认的 `StaticKeyProvider`。

## 3.8 历史数据迁移

存量明文数据**能正常读出**——读取时检测到不是密文（无 `ENC$` 前缀），原样返回，脱敏照常生效。

但要注意：**用确定性密文条件查不到存量明文记录**。拦截器会把查询条件加密成密文，而库里那条还是明文，两者永远不相等。

可行方案：

| 方案 | 做法 | 适用 |
|---|---|---|
| 双写 | 明文列 + 密文列并存，迁移完删明文列 | 可停机、数据量大 |
| 离线刷数 | 脚本批量读明文、加密、写回 | 可停机 |
| 主键读取 | 读路径不受影响，只有条件查询受影响 | 过渡期 |

## 3.9 列宽规划（上线前必查）

密文膨胀实测约 **4.3 倍**：

```
明文身份证 18 字符 → 密文 80 字符
```

| 字段类型 | 建议列宽 |
|---|---|
| 短字段（身份证、手机号、账号） | `VARCHAR(256)` |
| 中长字段（邮箱、地址） | `VARCHAR(512)` |
| 长文本（备注、描述） | `TEXT` |

> **实测**：`VARCHAR(18)` 写密文会触发 `ERROR 1406 Data too long for column`。
> MySQL 严格模式下报错是好事；**非严格模式会静默截断**，截断后的密文永远解不回来，
> 且没有任何报错——这是最危险的情况。

---

# 4. 数据脱敏

## 4.1 基本用法

```java
@Desensitize(rule = DesensitizeRule.MOBILE)
private String mobile;
```

脱敏**只作用于读取路径**，不改变数据库存储：

```
数据库：13812348000   （明文）
接口：  138****8000
```

## 4.2 内置规则

| 规则 | 说明 | 示例 |
|---|---|---|
| `CHINESE_NAME` | 姓名 | 张三 → 张*<br>张三丰 → 张** |
| `MOBILE` | 手机号 | 13812345678 → 138****5678 |
| `FIXED_PHONE` | 固话 | 01088886666 → 010****6666 |
| `ID_CARD` | 身份证 | 110101199003073328 → 110***********3328 |
| `EMAIL` | 邮箱 | zhangsan@example.com → zhan****@example.com |
| `BANK_CARD` | 银行卡 | 6222020200099998888 → 6222 **** **** 8888 |
| `ADDRESS` | 地址 | 北京市朝阳区XX街道 → 北京市朝阳区******** |
| `CAR_LICENSE` | 车牌 | 京A12345 → 京A****5 |
| `PASSWORD` | 密码 | 任意 → ****** |
| `HIDE` | 全脱敏 | 任意 → ****（等长） |
| `RETAIN` | 自定义保留 | `prefixKeep=2, suffixKeep=2`：ab****gh |
| `CUSTOM` | 自定义处理器 | 见 4.4 |

### 各规则的实现细节

| 规则 | 保留策略 | 说明 |
|---|---|---|
| `CHINESE_NAME` | 前 1 位 | 单字姓名整体遮蔽 |
| `MOBILE` | 前 3 后 4 | |
| `FIXED_PHONE` | 前 3 后 4 | |
| `ID_CARD` | 前 3 后 4 | |
| `EMAIL` | 本地部分前 4 | 本地部分 ≤ 4 位时整体遮蔽，域名完整保留 |
| `BANK_CARD` | 前 4 后 4 | 固定 4 组显示，不随卡号长度变化 |
| `ADDRESS` | 前 6 | 遮蔽部分**固定 8 位**，不暴露详细地址字数 |
| `CAR_LICENSE` | 前 2 后 1 | |
| `PASSWORD` | 无 | 固定 6 个遮蔽字符，不暴露原长度 |

## 4.3 「宁可多遮」原则

当**保留位数之和 ≥ 字符串长度**时，整体遮蔽，不保留任何原文。

```java
// 2 字姓名保留 1 位 → 张*
"张三"        → "张*"

// 单字姓名无法「保留又遮蔽」→ 整体遮蔽
"李"          → "*"

// 自定义规则保留 3+3=6 位，但原文只有 4 位 → 整体遮蔽
retain("abcd", head=3, tail=3)  → "****"
```

理由：如果按规则打算保留的部分已经覆盖了全文，说明数据本身不符合预期格式，
此时保留任何原文都可能暴露完整值。**宁可多遮，不可泄漏。**

## 4.4 自定义脱敏

### 优先级：多个参数一起写时，哪个决定结果？

框架按以下顺序选择**一个**处理器，注解中参数的书写顺序不影响结果：

1. **自定义 `handler` 最高优先级**。其余参数仍然可用，由处理器决定如何使用。框架不再推断或执行内置规则，也不执行下述内置规则冲突检查。
2. **保留位数**。没有自定义处理器时，只要 `prefixKeep` 或 `suffixKeep` 至少一项为非负数，就使用 `RETAIN`，未填的一侧按 0 位处理。例外：与 `PASSWORD`、`HIDE` 混用时，解析字段即抛出 `IllegalArgumentException`。
3. **内置 `rule`**。两侧均未指定时执行所选规则。显式指定 `RETAIN` 时，默认保留前 3 位、后 4 位。
4. **默认全遮蔽**。没有处理器、没有保留位数，且省略 `rule` 或指定 `CUSTOM` 时，使用 `HIDE`。

### 写法与结果对照

以下原文均为 `13812348000`。表中使用 `import static com.aoizz.jncrypt.enums.DesensitizeRule.*;`，也可以把 `MOBILE` 写作 `DesensitizeRule.MOBILE`。

| 注解 | 实际结果 | 说明 |
|---|---|---|
| `@Desensitize(rule = MOBILE)` | `138****8000` | 使用手机号规则 |
| `@Desensitize(rule = MOBILE, maskChar = '#')` | `138####8000` | 只换遮蔽字符，不改变保留位数 |
| `@Desensitize(prefixKeep = 2, suffixKeep = 1)` | `13********0` | 不用填规则 |
| `@Desensitize(rule = CUSTOM, prefixKeep = 2, suffixKeep = 1)` | `13********0` | 与省略规则相同 |
| `@Desensitize(rule = MOBILE, prefixKeep = 2, suffixKeep = 1, maskChar = '#')` | `13########0` | 覆盖手机号规则，遮蔽字符仍有效 |
| `@Desensitize(rule = MOBILE, prefixKeep = 2)` | `13*********` | 不沿用手机号规则的后 4 位 |
| `@Desensitize(rule = RETAIN, suffixKeep = 4)` | `*******8000` | 不沿用默认的前 3 位 |
| `@Desensitize(rule = RETAIN)` | `138****8000` | 两侧都未设置，使用前 3 后 4 |
| `@Desensitize(rule = MOBILE, prefixKeep = 0)` | `***********` | 0 表示明确不保留，和未填（-1）不同 |
| `@Desensitize(prefixKeep = 7, suffixKeep = 4)` | `***********` | 保留位数之和达到或超过原文长度时全遮蔽 |
| `@Desensitize` 或 `@Desensitize(rule = CUSTOM)` | `***********` | 不返回明文 |
| `@Desensitize(rule = HIDE, prefixKeep = 1)` | 配置异常，无脱敏结果 | 禁止部分显示 |
| `@Desensitize(rule = PASSWORD, suffixKeep = 0)` | 配置异常，无脱敏结果 | 显式设置 0 也算配置了位数 |

### 方式一：修改保留位数

```java
@Desensitize(prefixKeep = 2, suffixKeep = 2)
private String secret;          // abcdefgh → ab****gh

@Desensitize(rule = DesensitizeRule.RETAIN, prefixKeep = 0, suffixKeep = 3)
private String code;            // 12345678 → *****678
```

### 方式二：修改遮蔽字符

```java
@Desensitize(rule = DesensitizeRule.MOBILE, maskChar = '#')
private String mobile;          // 138####8000
```

### 方式三：完全自定义处理器

**第一步**，实现 `DesensitizeHandler`：

```java
public class RedactHandler implements DesensitizeHandler {

    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        // meta 里能拿到注解上传入的参数
        int head = meta.prefixKeep();
        int tail = meta.suffixKeep();
        char mask = meta.maskChar();

        if (plain.length() <= head + tail) {
            // 宁可多遮
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < plain.length(); i++) {
                sb.append(mask);
            }
            return sb.toString();
        }

        StringBuilder sb = new StringBuilder();
        sb.append(plain, 0, head);
        for (int i = head; i < plain.length() - tail; i++) {
            sb.append(mask);
        }
        if (tail > 0) {
            sb.append(plain, plain.length() - tail, plain.length());
        }
        return sb.toString();
    }
}
```

**第二步**，在注解上使用：

```java
@Desensitize(handler = RedactHandler.class, prefixKeep = 2, suffixKeep = 2)
private String secret;          // abcdefgh → ab****gh
```

**同时指定处理器、规则、位数和遮蔽字符：**

```java
@Desensitize(handler = RedactHandler.class, rule = DesensitizeRule.MOBILE,
             prefixKeep = 2, suffixKeep = 1, maskChar = '#')
private String mobile;
```

输入 `13812348000` 时，`RedactHandler` 收到的 `meta.rule()` 仍是 `MOBILE`，`meta.prefixKeep()` 为 2，`meta.suffixKeep()` 为 1，`meta.maskChar()` 为 `'#'`。它读取位数和遮蔽字符，没有读取规则，所以结果是 **`13########0`**，不是 `138####8000`。

| 只修改上述注解中的一项 | 实际结果 | 原因 |
|---|---|---|
| 将 `MOBILE` 改为 `HIDE` 或 `PASSWORD` | `13########0` | 仍由处理器决定，不报冲突，也不会自动全遮蔽 |
| 去掉 `suffixKeep` | `13#########` | 处理器收到的未指定保留位数为 0 |
| 换成 README 中的 `MyHandler.class` | `1###` | 该实现不读取任何注解参数，固定保留首字符并追加三个 `#` |

**注意：** 如果业务要求密码始终全遮蔽，请直接使用 `PASSWORD`，不要同时指定会保留原文的处理器。自定义处理器必须自行实现需要的保护逻辑。

处理器要求：

- **必须有无参构造方法**（组件会反射实例化并缓存）；
- **必须无状态、线程安全**（同一个实例会被并发调用）；
- 返回 `null` 会被当作空串处理。

### 方式四：业务码表脱敏

需要查表（例如把用户 ID 换成昵称）时：

```java
@Desensitize(handler = UserNameHandler.class)
private String userId;
```

```java
public class UserNameHandler implements DesensitizeHandler {

    // 通过静态持有或从 Spring 上下文获取
    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        return userService.nicknameOf(plain);   // 查库/查缓存
    }
}
```

> ⚠️ 处理器内如果查库，会产生额外查询。建议加缓存，或改用「读取后再由业务层转换」的方式。

## 4.5 与加密组合

```java
@Encrypt
@Desensitize(rule = DesensitizeRule.ID_CARD)
private String idCard;
```

读取顺序固定为 **先解密、后脱敏**：

```
数据库密文 → 解密得到明文 → 按规则脱敏 → 返回业务层
```

完整明文**不会**出现在返回结果里。

## 4.6 脱敏配置

```yaml
jncrypt:
  desensitize:
    enabled: true

    # 写时复制：脱敏返回副本，保护一级缓存里的明文
    copy-on-read: true

    # 最大递归深度，防御超深结构
    max-depth: 8

    # 全局默认遮蔽字符
    mask-char: '*'

    # 额外不递归进入的包（除了内置的 java./javax./spring 等）
    ignore-packages:
      - com.yourcompany.dto.internal
```

### copy-on-read 的作用

| 值 | 行为 | 风险 |
|---|---|---|
| `true`（默认） | 返回副本，缓存保留明文 | 每行多一次对象分配 |
| `false` | 原地修改 | 一级缓存会被写入脱敏值，同会话后续查询拿到脏数据 |

关闭时组件会打 WARN 日志。

---

# 5. 架构设计

## 5.1 整体结构

```
┌─────────────────────────────────────────────────┐
│                  业务代码 / Controller            │
│         看到的是明文（或脱敏后的值）                │
└──────────────────────▲──────────────────────────┘
                       │
┌──────────────────────┴──────────────────────────┐
│           MyBatis Executor 拦截层                │
│  ┌───────────────────────────────────────────┐  │
│  │ update()  → 快照 → 加密 → 执行 → 恢复明文   │  │
│  │ query()   → 执行 → 解密 → 脱敏（写时复制）  │  │
│  └───────────────────────────────────────────┘  │
└──────────────────────▲──────────────────────────┘
                       │
┌──────────────────────┴──────────────────────────┐
│                   引擎层                         │
│  CryptoEngine       算法调度 / IV 派生 / 失败策略 │
│  DesensitizeProcessor  规则执行 / 写时复制        │
│  ObjectGraphWalker  对象图遍历 / 环检测           │
└──────────────────────▲──────────────────────────┘
                       │
┌──────────────────────┴──────────────────────────┐
│                   元数据层                       │
│  MetaResolver   类 → EntityMeta（缓存）           │
│  FieldMeta      字段 → 规则 + 反射访问器          │
└──────────────────────▲──────────────────────────┘
                       │
┌──────────────────────┴──────────────────────────┐
│                    SPI 层                        │
│  CryptoAlgorithm / KeyProvider / DesensitizeHandler│
└─────────────────────────────────────────────────┘
```

## 5.2 模块划分

```
jncrypt/
├── jncrypt-core                    核心，无 Spring 依赖
│   ├── annotation/                 @Encrypt / @Desensitize
│   ├── enums/                      规则、算法、失败策略枚举
│   ├── crypto/                     加密引擎与算法实现
│   ├── desensitize/                脱敏引擎与内置规则
│   ├── meta/                       注解解析与元数据缓存
│   ├── core/                       对象图遍历、处理器
│   ├── mybatis/                    MyBatis 拦截器
│   ├── tk/                         类型处理器
│   └── spi/                        扩展接口
│
├── jncrypt-spring-boot-starter     自动装配
│
└── jncrypt-samples/                示例工程
```

`jncrypt-core` 不依赖 Spring，可以脱离 Spring 独立使用（也便于测试）。

## 5.3 拦截点为什么选 Executor

MyBatis 提供多个可拦截点：

| 拦截点 | 能拿到什么 | 是否采用 |
|---|---|---|
| `Executor.update/query` | 方法参数与结果**对象** | ✅ 采用 |
| `StatementHandler` | `BoundSql`、参数表 | ❌ 不采用 |
| `ResultSetHandler` | 结果对象 | ❌ 不采用 |
| `ParameterHandler` | 单个参数值 | ❌ 不采用 |

**为什么不用 StatementHandler：** 那里拿到的是 `BoundSql` 和展开后的参数列表，改动它意味着改动 SQL 与 `foreach` 展开结果，动态 SQL、批量、分页都会跟着坏。

**为什么只拦截 4 参数 `query`：** `CachingExecutor.query(4 参)` 内部转调 6 参数版本是在真实 target 上直接调用，不经过代理，所以不会二次脱敏。如果同时注册两个签名，未命中缓存时会各执行一次。

## 5.4 写路径：快照—加密—恢复

```
1. 遍历对象图，记录所有加密字段的明文（String 不可变，快照只存引用）
2. 原地写入密文
3. invocation.proceed()  ← 执行 SQL，主键回填到原对象
4. finally 恢复明文
```

### 为什么不用深拷贝

MyBatis 的 `useGeneratedKeys` 会把自增主键回写到**参数对象**上。如果传深拷贝进去：

```
深拷贝方案：
  原对象(id=null) ──拷贝──> 副本(id=null)
  插入 SQL ← 副本
  主键回填 → 副本(id=1)     ❌ 原对象还是 null

快照方案：
  原对象 ← 原地加密
  插入 SQL ← 原对象
  主键回填 → 原对象(id=1)   ✅
  finally 恢复明文
```

## 5.5 读路径：解密原地、脱敏复制

```
invocation.proceed()  ← 执行查询（可能命中一级缓存）
        │
        ├─ 解密：原地修改
        │    幂等（已是明文的值无 ENC$ 前缀，直接跳过）
        │    缓存里存明文，符合「查询即明文」语义
        │
        └─ 脱敏：写时复制
             只 clone 位于有规则路径上的对象
             不含规则的子树复用原引用
             缓存保留明文，业务拿到副本
```

### 为什么脱敏必须复制

`Executor.query` 的拦截点在 `CachingExecutor` **外层**，命中一级缓存时返回的就是缓存里那份引用。原地脱敏会把 `138****8000` 写进缓存，导致：

- 同会话后续查询拿到已脱敏的值；
- 持有同一引用的其它业务代码看到脏数据。

## 5.6 对象图遍历

### 支持的数据形态

- 单个实体、任意 POJO
- `List` / `Set` / 数组
- `Map`（含 `@Param` 生成的 `ParamMap`）
- 多级嵌套实体
- 无泛型集合
- 循环引用（`IdentityHashMap` 环检测）
- MyBatis-Plus 的 `ParamMap{et, ew}`

### 安全机制

| 机制 | 作用 |
|---|---|
| 环检测 | `IdentityHashMap` 记录已访问对象，防自引用/双向关联死循环 |
| 深度上限 | 默认 8 层，超限停止下钻 |
| 类型白名单 | 标量类型直接跳过，不反射 |
| 包黑名单 | JDK / Spring / MyBatis / MP Wrapper 等不进入 |
| 静态嵌套类支持 | `static class` 可正常处理（含无参构造） |

## 5.7 MyBatis-Plus Wrapper 的三条路径

MP 的 Wrapper 把参数存在三个不同位置，必须分别处理：

| 写法 | 生成的 SQL | 参数在哪 | 处理方式 |
|---|---|---|---|
| `qw.eq("col", v)` | `col = #{ew.paramNameValuePairs.MPGENVAL1}` | `paramNameValuePairs` | 从 SQL 片段反推列名 |
| `new QueryWrapper<>(e)` | 由 MP 依 entity 动态生成 | **pairs 为空**，值在 entity 上 | 直接改 entity 字段 |
| `qw.in("col", list)` | 多个 `MPGENVAL*` | 同上 | 按顺序配对 |

实现放在 `MybatisPlusWrapperSupport`，**全程反射访问，不引 MP 编译期依赖**——组件要能在没有 MP 的项目里正常工作，也不能绑死某个 MP 版本。

## 5.8 启动自检

```java
engine.selfCheck();     // Bean 初始化时调用
```

自检内容：

1. 用固定向量跑一遍加解密往返；
2. 确定性加密两次必须得到相同密文；
3. **绕开失败策略**直接调用算法层。

第 3 点很关键：如果自检走 `encrypt()`/`decrypt()`，异常会被 `RETURN_ORIGINAL` 吞掉，自检本身会误判为通过。

## 5.9 性能考量

| 环节 | 开销 | 优化 |
|---|---|---|
| 注解解析 | 每类一次 | `MetaResolver` 缓存 |
| 字段访问 | 反射 | `setAccessible(true)` + 缓存 `Field` |
| 对象遍历 | O(规则字段数) | 元数据只收录有规则或需下钻的字段 |
| 脱敏复制 | 有规则路径上的对象 | 无规则子树复用引用 |
| 加解密 | 微秒级/字段 | SM4 轮密钥可缓存（如需） |

---

# 6. API 文档

## 6.1 注解

### `@Encrypt`

标注在**字段**上，控制加解密行为。

| 属性 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `algorithm` | `String` | `""` | 算法名，空表示用全局默认 |
| `query` | `QueryMode` | `NONE` | 查询模式 |

```java
@Encrypt
private String a;

@Encrypt(algorithm = "AESGCM")
private String b;

@Encrypt(query = QueryMode.EQUAL)
private String accountNo;
```

### `@Desensitize`

标注在**字段**上，控制读取时的脱敏行为。

| 属性 | 类型 | 默认值 | 说明 |
|---|---|---|---|
| `rule` | `DesensitizeRule` | `CUSTOM` | 内置规则 |
| `handler` | `Class<? extends DesensitizeHandler>` | 无 | 最高优先级；其他参数通过 `DesensitizeMeta` 传入，见 [§4.4](#44-自定义脱敏) |
| `prefixKeep` | `int` | `-1` | 保留前 n 位；单独指定时不保留末尾 |
| `suffixKeep` | `int` | `-1` | 保留后 n 位；单独指定时不保留开头 |
| `maskChar` | `char` | `'*'` | 遮蔽字符 |

```java
@Desensitize(rule = DesensitizeRule.MOBILE)
private String a;

@Desensitize(rule = DesensitizeRule.RETAIN, prefixKeep = 2, suffixKeep = 2)
private String b;

@Desensitize(handler = MyHandler.class)
private String c;
```

## 6.2 枚举

### `DesensitizeRule`

| 值 | 说明 |
|---|---|
| `CHINESE_NAME` | 姓名，保留姓氏 |
| `MOBILE` | 手机号，保留前 3 后 4 |
| `FIXED_PHONE` | 固话，保留前 3 后 4 |
| `ID_CARD` | 身份证，保留前 3 后 4 |
| `EMAIL` | 邮箱，本地部分保留前 4 |
| `BANK_CARD` | 银行卡，固定 4 组 |
| `ADDRESS` | 地址，保留前 6 + 固定 8 星 |
| `CAR_LICENSE` | 车牌，保留前 2 后 1 |
| `PASSWORD` | 密码，全遮蔽 6 位 |
| `HIDE` | 全遮蔽，等长 |
| `RETAIN` | 自定义保留首尾 |
| `CUSTOM` | 配合 `handler` 使用 |

### `QueryMode`

| 值 | 说明 |
|---|---|
| `NONE` | 默认，随机 IV，不可查询 |
| `EQUAL` | 确定性加密，支持等值查询 |

### `FailStrategy`

| 值 | 说明 |
|---|---|
| `RETURN_ORIGINAL` | 返回原值（需显式开启） |
| `THROW` | 抛异常 |
| `NULL` | 返回 null |

## 6.3 SPI 接口

### `CryptoAlgorithm`

自定义加密算法。

```java
public interface CryptoAlgorithm {

    /** 算法名，会写入密文前缀，用于解密时路由 */
    String name();

    /** 加密 */
    byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv);

    /** 解密 */
    byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv);

    /** IV 长度（字节）。0 表示不使用 IV */
    int ivLength();

    /** 密钥长度（字节）。引擎会把任意长度密钥归一化到此长度 */
    default int keyLength() { return 16; }

    /** 是否确定性算法 */
    boolean deterministic();
}
```

**完整实现示例**（AES-128-CBC 风格的自定义算法）：

```java
@Component
public class MyAesAlgorithm implements CryptoAlgorithm {

    @Override
    public String name() {
        return "MYAES";          // 会出现在密文前缀里
    }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        try {
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.ENCRYPT_MODE,
                   new SecretKeySpec(key.keyUnsafe(), "AES"),
                   new IvParameterSpec(iv));
            return c.doFinal(plain);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("加密失败", e);
        }
    }

    @Override
    public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
        try {
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE,
                   new SecretKeySpec(key.keyUnsafe(), "AES"),
                   new IvParameterSpec(iv));
            return c.doFinal(cipher);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("解密失败", e);
        }
    }

    @Override
    public int ivLength() {
        return 16;              // AES 块大小
    }

    @Override
    public int keyLength() {
        return 16;
    }

    @Override
    public boolean deterministic() {
        return false;
    }
}
```

注册后即可使用：

```java
@Encrypt(algorithm = "MYAES")
private String field;
```

**注意事项：**

| 项 | 说明 |
|---|---|
| `name()` | 必须唯一；与内置同名会**覆盖**内置实现 |
| `ivLength()` | 返回 0 表示不用 IV（如流加密） |
| `keyLength()` | 引擎会把任意长度密钥归一化到此长度：长了截取 SM3 摘要，短了用 SM3 扩展 |
| `deterministic()` | 返回 `true` 时，IV 由明文派生，支持等值查询 |
| 线程安全 | 必须无状态，会被并发调用 |
| 异常 | 抛任何异常都会触发失败策略 |

### `KeyProvider`

自定义密钥来源。

```java
public interface KeyProvider {

    /** 当前用于加密的主密钥 */
    KeyEntry primary();

    /** 按版本取密钥，用于解密历史密文 */
    KeyEntry byVersion(String version);

    /** 是否支持多版本共存 */
    default boolean supportsRotation() { return false; }
}
```

**接入 KMS 示例：**

```java
@Component
public class VaultKeyProvider implements KeyProvider {

    private final VaultClient vault;
    private final Map<String, KeyEntry> cache = new ConcurrentHashMap<>();

    public VaultKeyProvider(VaultClient vault) {
        this.vault = vault;
    }

    @Override
    public KeyEntry primary() {
        return byVersion(vault.currentKeyVersion());
    }

    @Override
    public KeyEntry byVersion(String version) {
        return cache.computeIfAbsent(version, v -> {
            byte[] key = vault.readSecret("jncrypt/" + v);
            return new KeyEntry(v, key);
        });
    }

    @Override
    public boolean supportsRotation() {
        return true;
    }
}
```

### `DesensitizeHandler`

自定义脱敏规则。

```java
public interface DesensitizeHandler {

    /**
     * @param plain 原始明文，保证非 null
     * @param meta  注解参数与字段上下文
     * @return 脱敏后的值，不得返回 null
     */
    String mask(String plain, DesensitizeMeta meta);

    /** 处理器名称 */
    default String name() { return getClass().getName(); }
}
```

**实现示例：**

```java
public class IdLastFourHandler implements DesensitizeHandler {

    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        if (plain.length() <= 4) {
            return repeat(meta.maskChar(), plain.length());
        }
        int keep = 4;
        return repeat(meta.maskChar(), plain.length() - keep)
                + plain.substring(plain.length() - keep);
    }

    private String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
        return sb.toString();
    }
}
```

```java
@Desensitize(handler = IdLastFourHandler.class)
private String certNo;          // 110101199001011234 → **************1234
```

**注意事项：**

- 必须有**无参构造方法**；
- 必须**无状态、线程安全**；
- 返回 `null` 会被当作空串；
- 抛异常时保留原值并记录 WARN 日志（不会中断业务）。

## 6.4 类型处理器

### 使用场景

不想在实体上加注解、或只能在 Mapper XML 里声明映射时使用。

### 内置实现

| 类 | 支持类型 |
|---|---|
| `EncryptStringTypeHandler` | `String` |
| `EncryptLongTypeHandler` | `Long` |

### 用法一：注解式 Mapper

```java
public interface AccountMapper {

    @Insert("INSERT INTO t_account(card_no, secret_id) VALUES("
        + "#{cardNo, typeHandler=com.aoizz.jncrypt.tk.EncryptStringTypeHandler}, "
        + "#{secretId, typeHandler=com.aoizz.jncrypt.tk.EncryptLongTypeHandler})")
    int insert(Account a);

    @Select("SELECT id, card_no, secret_id FROM t_account WHERE id = #{id}")
    @Results({
        @Result(column = "id", property = "id"),
        @Result(column = "card_no", property = "cardNo",
                typeHandler = EncryptStringTypeHandler.class),
        @Result(column = "secret_id", property = "secretId",
                typeHandler = EncryptLongTypeHandler.class)
    })
    Account selectById(@Param("id") Long id);
}
```

实体**完全不需要加注解**：

```java
public class Account {
    private Long id;
    private String cardNo;      // 没有 @Encrypt
    private Long secretId;      // 没有 @Encrypt
}
```

### 用法二：XML Mapper

```xml
<resultMap id="accountMap" type="com.demo.Account">
    <id column="id" property="id"/>
    <result column="card_no" property="cardNo"
            typeHandler="com.aoizz.jncrypt.tk.EncryptStringTypeHandler"/>
    <result column="secret_id" property="secretId"
            typeHandler="com.aoizz.jncrypt.tk.EncryptLongTypeHandler"/>
</resultMap>

<insert id="insert" parameterType="com.demo.Account">
    INSERT INTO t_account(card_no, secret_id)
    VALUES(
        #{cardNo, typeHandler=com.aoizz.jncrypt.tk.EncryptStringTypeHandler},
        #{secretId, typeHandler=com.aoizz.jncrypt.tk.EncryptLongTypeHandler}
    )
</insert>
```

### 用法三：自定义 TypeHandler

继承 `AbstractCryptTypeHandler<T>`，实现两个方法：

```java
public class EncryptDateTypeHandler extends AbstractCryptTypeHandler<Date> {

    public EncryptDateTypeHandler() {
        super(Date.class);
    }

    @Override
    protected String toStringValue(Date value) {
        return String.valueOf(value.getTime());     // 转时间戳
    }

    @Override
    protected Date fromString(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            return new Date(Long.parseLong(text));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
```

### 重要注意事项

| 项 | 说明 |
|---|---|
| **不要混用** | 同一字段同时用注解和 TypeHandler 会重复加解密。引擎有 `ENC$` 前缀判定兜底，但仍建议只选一种 |
| **String 内置 handler** | MyBatis 对 `String` 有内置 handler，`type-handlers-package` 不会自动替换，必须显式声明 |
| **对 where 条件生效** | TypeHandler 会作用于**所有**参数，包括 where 条件。这是优点（等值查询自动可用），但 `like` 条件的参数也会被整体加密——注意行为 |
| **依赖引擎初始化** | TypeHandler 需要 `CryptoEngine`，由 starter 自动注入；非 Spring 环境需手动调用 `AbstractCryptTypeHandler.setGlobalEngine()` |

## 6.5 配置项完整参考

```yaml
jncrypt:
  # 总开关
  enabled: true

  desensitize:
    # 是否启用脱敏
    enabled: true

    # 写时复制：true 返回副本（安全），false 原地修改（有缓存污染风险）
    copy-on-read: true

    # 最大递归深度
    max-depth: 8

    # 全局默认遮蔽字符
    mask-char: '*'

    # 额外不递归进入的包
    ignore-packages: []

  crypto:
    # 是否启用加解密
    enabled: true

    # 默认算法：SM4CBC | SM4DET | AESGCM | 自定义
    algorithm: SM4CBC

    # 主密钥（必需）
    key: ${JNCRYPT_KEY}

    # 主密钥版本
    key-version: v1

    # 历史密钥（仅解密）：版本号 → 密钥
    legacy-keys:
      v0: ${JNCRYPT_LEGACY_KEY}

    # 失败策略：RETURN_ORIGINAL | THROW | NULL
    fail-strategy: THROW
    decrypt-fail-strategy: 'NULL'

  mybatis:
    # 是否拦截 update 做加密
    intercept-write: true

    # 精确跳过的 statementId
    exclude-statements:
      - "com.demo.mapper.AuditMapper.insert"

    # 正则跳过
    exclude-patterns:
      - ".*\\.migration\\..*"

    # 若非空，只处理命中的
    include-patterns: []
```

## 6.6 核心 API

### `CryptoEngine`

```java
public class CryptoEngine {

    /** 加密；失败时按 fail-strategy 处理 */
    String encrypt(String plain, String algorithm, String queryMode);

    /** 解密；非密文原样返回 */
    String decrypt(String value);

    /** 是否为密文（检查 ENC$ 前缀） */
    boolean isCipher(Object value);

    /** 启动自检，失败抛 IllegalStateException */
    void selfCheck();

    /** 累计加密失败次数（接入监控） */
    long encryptFailures();

    /** 累计解密失败次数 */
    long decryptFailures();

    /** 默认算法名 */
    String defaultAlgorithm();

    /** 已注册的算法名集合 */
    Set<String> registeredAlgorithms();
}
```

### `CryptoProcessor`

用于需要手动处理的场景（非 MyBatis 链路）：

```java
public class CryptoProcessor {

    /** 写前加密，返回可恢复的快照 */
    Snapshot encryptInPlace(Object root);

    /** 只加密确定性字段（用于查询条件） */
    Snapshot encryptInPlace(Object root, boolean deterministicOnly);

    /** 读后解密 */
    void decryptInPlace(Object root);

    /** 处理 Wrapper 中的参数 */
    Snapshot encryptWrapperParams(Object param,
                                  Collection<Class<?>> types,
                                  Map<String, String> columnToProperty);

    /** 解密失败后置空的字段数 */
    long failedDecryptions();
}
```

`Snapshot` 必须在 `finally` 中恢复：

```java
Snapshot snap = cryptoProcessor.encryptInPlace(obj);
try {
    doSomething();
} finally {
    snap.restore();
}
```

### `DesensitizeProcessor`

```java
public class DesensitizeProcessor {

    /** 脱敏，可能返回新对象（写时复制） */
    Object desensitize(Object root);

    /** 原地脱敏（危险：会修改原对象） */
    void maskInPlace(Object root);
}
```

### `JncryptContext`（作用域控制）

如果需要在某段代码里临时关闭脱敏：

```java
// 目前通过配置控制；按请求关闭需要在业务层自行实现
@Autowired
private DesensitizeProcessor processor;

public User rawQuery(Long id) {
    User u = userMapper.selectById(id);
    // 注意：这里拿到的已经是脱敏值，无法还原
    return u;
}
```

> ⚠️ 当前版本**不支持**按请求动态开关。脱敏在拦截器层已经执行，
> 业务层拿到的是已脱敏的副本。需要原值的场景应走独立的、被
> `exclude-statements` 排除的查询语句。

### JPA 字段转换器

在使用 Hibernate 的 Spring Boot 项目中引入 Jncrypt Starter 和 `spring-boot-starter-data-jpa`，配置 `jncrypt.crypto.key`。无需 MyBatis。使用 Spring Boot 3 时：

```java
import com.aoizz.jncrypt.jpa.jakarta.EncryptedConverter;
import com.aoizz.jncrypt.jpa.jakarta.SearchableConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class Customer {
    @Id
    private Long id;

    @Convert(converter = EncryptedConverter.class)
    private String mobile;

    @Convert(converter = SearchableConverter.class)
    private String account;
}
```

Spring Boot 2.7 将两组导入中的 `jakarta` 换成 `javax`。转换器由 Spring 集成的 Hibernate 注入引擎，共用全局默认算法、密钥和版本。仅标注 `@Encrypt` 不会触发 JPA 转换。

- `EncryptedConverter` 用于普通 String 字段；按密文长度预留足够列宽。
- `SearchableConverter` 使用 EQUAL 模式，可向 JPQL 的 `where customer.account = :account` 传入明文。默认 SM4CBC 支持该模式。相同值会泄露相等性；查询只使用当前主密钥，轮换前需安排数据迁移。不支持模糊匹配或自动转换原生 SQL 参数。
- 托管实体保留明文，JPA 不自动执行 `@Desensitize`。需要展示脱敏时，复制到 DTO 后调用 `DesensitizeProcessor.desensitize(dto)` 并返回其结果，避免脏检查写回脱敏值。

### 流式查询

在 Mapper 中任选一种写法。查询参数沿用现有的等值加密规则，读取每条实体时先解密再脱敏，无需新增配置。

```java
@Select("SELECT id, mobile, id_card AS idCard FROM t_user ORDER BY id")
@Options(fetchSize = 500)
Cursor<User> scanUsers();

@Select("SELECT id, mobile, id_card AS idCard FROM t_user ORDER BY id")
@Options(fetchSize = 500)
@ResultType(User.class)
void visitUsers(ResultHandler<User> handler);
```

使用 `Cursor` 时需 MyBatis 提供 `Executor.queryCursor`。请在同一 SqlSession 内完成迭代；Spring 中可在事务方法内打开并消费游标，避免把游标返回到事务外。

```java
try (Cursor<User> users = mapper.scanUsers()) {
    for (User user : users) {
        exportRow(user);
    }
}

mapper.visitUsers(context -> {
    exportRow(context.getResultObject());
    if (context.getResultCount() == 1000) {
        context.stop();
    }
});
```

`fetchSize` 是给 JDBC 驱动的提示，不保证分批读取。请按实际驱动配置并验证内存占用，消费端也应避免累积所有行。复杂嵌套映射需确保每个父对象的行连续、回调时已组装完整。

#### MySQL 百万行复测

启动 sample-basic 的 MySQL 8.4 后，在项目根目录运行（PowerShell）：

```powershell
$previous = $env:JAVA_TOOL_OPTIONS
try {
    $env:JAVA_TOOL_OPTIONS = "$previous -Xmx192m"
    mvn -pl :sample-basic -am '-Dtest=MillionRowStreamTest' '-Dstream.million=true' '-Dsurefire.failIfNoSpecifiedTests=false' test
} finally {
    $env:JAVA_TOOL_OPTIONS = $previous
}
```

默认跳过该测试。测试用临时表复制一条加密样本生成 100 万个不同 ID，开启 `useCursorFetch=true`、`fetchSize=1000`。两种接口分别扫描全表，逐行校验顺序、账号解密及身份证和手机脱敏。日志 `STREAM` 统计查询到校验结束的时间，不含造数；每千行采样一次 JVM 已用堆，取最大采样值，不代表进程内存峰值。

## 6.7 常见问题

### Q: 加密了但查询查不到

| 排查项 | 说明 |
|---|---|
| 字段用了随机 IV？ | 随机 IV 每次密文不同，无法等值查询。改用 `@Encrypt(query = EQUAL)` |
| 存量明文数据？ | 条件会被加密，与库中明文不匹配。需先刷数 |
| 参数名与字段名不匹配？ | 组件会自动从 SQL 解析，但复杂动态 SQL 可能失败 |

### Q: 数据库里还是明文

| 排查项 | 说明 |
|---|---|
| 字段有 `@Encrypt` 吗？ | |
| 写入走的是 MyBatis 吗？ | `JdbcTemplate` 直连不走拦截器 |
| statement 被排除了吗？ | 检查 `exclude-statements` |
| 密钥配错？ | 检查启动日志有无自检失败 |
| 字段类型支持吗？ | 仅 String 与基本类型包装类 |

### Q: 主键没回填

通常是因为用了深拷贝方案。本组件用「快照-恢复」，不会影响主键回填。
如果仍有问题，检查是否同时装了其它修改参数对象的插件。

### Q: 和分页插件冲突

MyBatis 的 `Plugin.wrap` 是嵌套代理，**后注册的在最外层先执行**。
与分页、MP 租户/数据权限插件共存时需验证相对顺序。

### Q: 中文乱码

连接串需指定字符集：

```
jdbc:mysql://...?useUnicode=true&characterEncoding=UTF-8&connectionCollation=utf8mb4_unicode_ci
```

密文本身是 base64（纯 ASCII），不受字符集影响；乱码通常出现在明文字段上。

---

## 附录 A：示例工程

`jncrypt-samples/` 下有**两个**可直接运行的工程：

```
jncrypt-samples/
├── sample-basic/        基础用法（37 个测试）
└── sample-extension/    扩展用法（17 个测试）
```

### sample-basic：基础用法

```bash
cd jncrypt-samples/sample-basic
docker compose up -d      # 起 MySQL，自动建库建表
mvn test                  # 37 个测试
mvn spring-boot:run       # 启动，端口 8080
```

内容：

- 完整实体定义（5 种注解组合）
- REST 接口（可直接 curl）
- 37 个测试：加密 / 脱敏 / 查询 / 边界 / HTTP
- 建表脚本（含列宽说明、唯一索引、普通索引）

### sample-extension：扩展用法

```bash
cd jncrypt-samples/sample-extension
mvn test                  # 17 个测试（复用同一个 MySQL 容器）
mvn spring-boot:run       # 启动，端口 8081
```

**每个扩展点都有独立示例类：**

| 示例类 | 演示内容 |
|---|---|
| `crypto/XorAlgorithm` | 自定义算法（教学用，演示最小实现） |
| `crypto/AesCbcAlgorithm` | 自定义算法（真实可用的 AES-128-CBC） |
| `desensitize/CustomMaskHandler` | 自定义脱敏：按注解参数保留首尾 |
| `desensitize/KeepLastFourHandler` | 自定义脱敏：只保留后 4 位 |
| `desensitize/UsernameMaskHandler` | 自定义脱敏：按长度分档 |
| `key/InMemoryKmsKeyProvider` | 自定义密钥来源（模拟 KMS，含版本轮换） |
| `handler/EncryptDateTypeHandler` | 自定义类型处理器（Date 字段） |

每个类都有详细的 Javadoc，说明**为什么这样写**而不只是**怎么写**。

### 两个模块的关系

| | sample-basic | sample-extension |
|---|---|---|
| 关注点 | 开箱即用的完整链路 | 如何替换/扩展内置能力 |
| 数据库 | `jncrypt_demo` | `jncrypt_ext`（同一个 MySQL 容器） |
| 端口 | 8080 | 8081 |
| 自定义 Bean | 无 | 算法 × 2、脱敏 × 3、KeyProvider × 1 |

## 附录 B：兼容性矩阵

实测通过（26 个组合）：

| 维度 | 覆盖范围 |
|---|---|
| JDK | 8 / 11 / 17 / 21 / 24 / 25 / 26 |
| MyBatis | 3.2.8 – 3.5.19 |
| MyBatis-Plus | 3.5.5 / 3.5.9 / 3.5.17 |
| Spring Boot | 2.7 / 3.x |
| 数据库 | MySQL 8.4 / PostgreSQL 17 |

运行：`bash run-matrix.sh`

## 附录 C：上线检查清单

- [ ] 密钥从环境变量/配置中心注入，不在代码仓库里
- [ ] 所有加密列的宽度按明文的 **4 倍以上** 预留，长文本用 `TEXT`
- [ ] 需要查询的字段用 `@Encrypt(query = EQUAL)`，其余用随机 IV
- [ ] 存量数据迁移方案已确定（双写 / 离线刷数）
- [ ] 接入 `encryptFailures()` / `decryptFailures()` 监控
- [ ] 确认与其它 MyBatis 插件的执行顺序
- [ ] 敏感实体的 `toString()` 已覆写（避免明文进日志）
- [ ] 接口返回的 DTO 确认不含未脱敏字段

# Jncrypt

[可运行示例手册](EXAMPLES.md) · [首次运行（无需 Docker）](EXAMPLES.md#第一次运行) · [JPA](EXAMPLES.md#jpa-持久化) · [流式查询](EXAMPLES.md#流式导出) · [MyBatis-Plus](EXAMPLES.md#mybatis-plus-查询)

[![Maven Central](https://img.shields.io/maven-central/v/com.aoizz/jncrypt-spring-boot-starter)](https://central.sonatype.com/artifact/com.aoizz/jncrypt-spring-boot-starter)

企业级数据安全组件：**MyBatis 透明脱敏与加解密、Spring Data JPA 字段加解密**。

JPA 项目请使用 [JPA 字段转换器](DOCUMENTATION.md#jpa-字段转换器)，无需引入 MyBatis。下方注解示例适用于 MyBatis。

业务代码零侵入——引入 starter、在实体字段上打注解，就完成「入库加密、出库解密、读取脱敏」。

```xml
<dependency>
    <groupId>com.aoizz</groupId>
    <artifactId>jncrypt-spring-boot-starter</artifactId>
    <version>0.1.1</version>
</dependency>
```

Starter 已包含 Core。非 Spring Boot 项目可单独引入：

```xml
<dependency>
    <groupId>com.aoizz</groupId>
    <artifactId>jncrypt-core</artifactId>
    <version>0.1.1</version>
</dependency>
```

无需额外配置 Maven 仓库。参见[快速开始](#快速开始)和[完整使用说明](DOCUMENTATION.md)。

---

## 它做什么

```java
public class User {
    private Long id;

    @Desensitize(rule = DesensitizeRule.MOBILE)
    private String mobile;          // 库里存明文，接口返回 138****8000

    @Encrypt
    private String idCard;          // 库里存密文，接口返回解密后的明文

    @Encrypt
    @Desensitize(rule = DesensitizeRule.ID_CARD)
    private String bankCard;        // 库里存密文，接口返回解密后再脱敏的值

    @Encrypt(query = QueryMode.EQUAL)
    private String accountNo;       // 确定性加密，支持 where account_no = #{accountNo}
}
```

```java
// 业务代码：完全不知道这些机制存在
User user = new User();
user.setMobile("13812348000");
user.setIdCard("110101199001011234");
mapper.insert(user);

user.getId();       // 自增主键已回填
user.getIdCard();   // 仍是明文 —— 保存后对象可以继续用

User loaded = mapper.selectById(user.getId());
loaded.getMobile();   // "138****8000"
loaded.getIdCard();   // "110101********1234"
```

数据库里：

```
ID  NAME    MOBILE        ID_CARD
1   张三    13812348000   ENC$1$SM4CBC$v1$q83vASNFZ4mr...
```

---

## 快速开始

**1. 加依赖**（见上）

**2. 配密钥**

```yaml
jncrypt:
  crypto:
    key: ${JNCRYPT_KEY}      # 从环境变量注入，不要写死在配置文件里
    key-version: v1
    algorithm: SM4CBC
```

密钥可以是 Base64、十六进制，或任意字符串（会派生到算法要求的长度）。生产环境请实现 `KeyProvider` 接入 KMS / Vault。

**3. 打注解**

启动时组件会自检加解密链路，失败直接启动失败——避免密钥配错却静默以明文读写。

---

## 核心设计决策

### 只在对象层工作，不解析 SQL

所有能力建立在「遍历 Java 对象图 + 按规则改字段值」上，不依赖 JSqlParser、不拼接 SQL。这是兼容任意 SQL、MyBatis-Plus Wrapper、多数据源、分页插件的根本前提。

代价：范围查询、排序、聚合不支持（见[已知限制](#已知限制)）。

### 写路径用「快照—加密—恢复」，不是深拷贝

MyBatis 的 `useGeneratedKeys` 把自增主键回写到**参数对象**上。如果传深拷贝进去，主键会回填到拷贝，业务拿到的原对象 `id` 仍是 null。

所以 `Executor.update` 拦截点的做法是：

1. 遍历对象图，记下加密字段的明文（String 不可变，快照只存引用，零分配）
2. 原地写入密文
3. `proceed()` 执行 SQL
4. `finally` 恢复明文

结果：原对象引用与内容都不变，主键回填正常，`foreach` 批量插入天然透明。

### 读路径：解密原地改，脱敏写时复制

MyBatis 一级缓存默认 `SESSION` 作用域，而 `Executor.query` 拦截点位于 `CachingExecutor` **外层**——返回的对象可能就是缓存里那份引用。

- **解密**原地修改。解密是幂等的（已是明文的值不具备 `ENC$` 前缀，会被跳过），缓存里存明文符合「查询即明文」的语义。
- **脱敏**写时复制。只有位于「含脱敏规则路径上」的对象才 clone，不含规则的子树复用引用。这样缓存始终保留明文，业务拿到脱敏副本。

如果原地脱敏，`138****8000` 会被写进缓存，同一会话的后续查询和持有同一引用的其它业务都会看到脏数据。

### 密文带格式前缀

```
ENC$<格式版本>$<算法>$<密钥版本>$<base64(iv || ciphertext)>
```

一个前缀换来四件事：

1. **幂等**：`isCipher` 命中即跳过，TypeHandler 与拦截器叠加不会二次加密
2. **密钥轮换**：按密钥版本路由解密，新旧密文可以共存
3. **历史明文兼容**：读到无前缀的值原样返回，支持渐进迁移
4. **混合场景兜底**：结果集为 Map 时无法靠注解判断，可凭前缀识别

### 确定性加密与它的代价

`@Encrypt(query = QueryMode.EQUAL)` 用 `HMAC-SM3(key, plaintext)` 派生 IV，同一明文恒得同一密文，因此支持：

```java
@Select("SELECT ... FROM t_user WHERE account_no = #{accountNo}")
User selectByAccountNo(@Param("accountNo") String accountNo);   // 传明文即可
```

**代价是泄露相等性与频率分布**——相同手机号在库里是相同的密文，攻击者无法解出明文，但能看出「这两个用户是同一个人」。仅在字段需要参与 `where` 等值条件或唯一索引时使用。

---

## 内置脱敏规则

| 规则 | 说明 | 示例 |
|---|---|---|
| `CHINESE_NAME` | 姓名脱敏 | 张三 → 张*<br>张三丰 → 张** |
| `PHONE` (`MOBILE`) | 电话脱敏 | 13812345678 → 138****5678 |
| `ID_CARD` | 身份证脱敏 | 110101199003073328 → 110***********3328 |
| `EMAIL` | 邮箱脱敏 | zhangsan@example.com → zhan****@example.com |
| `BANK_CARD` | 银行卡脱敏 | 6222020200099998888 → 6222 **** **** 8888 |
| `ADDRESS` | 地址脱敏 | 北京市朝阳区XX街道 → 北京市朝阳区******** |
| `HIDE` | 全脱敏 | 任意 → ****（等长） |
| `RETAIN` | 自定义起止 | `prefixKeep=2, suffixKeep=2`：abcdefgh → ab****gh |
| `FIXED_PHONE` | 固话 | 01088886666 → 010****6666 |
| `CAR_LICENSE` | 车牌 | 京A12345 → 京A****5 |
| `PASSWORD` | 密码 | 任意 → ****** |
| `CUSTOM` | 自定义处理器 | 实现 `DesensitizeHandler` |

规则引擎有「宁可多遮」的保护：**当保留位数之和 ≥ 字符串长度时整体遮蔽**，不保留任何原文。
例如 4 位邮箱本地部分 `lisi` 按「保留前 4」会整体遮蔽为 `****`，而不是原样输出。

### 脱敏优先级与冲突示例

**`handler` 最高优先级，其次是保留位数，再次是内置规则，最后默认全遮蔽。**
指定处理器后，`rule`、`prefixKeep`、`suffixKeep` 和 `maskChar` 仍通过 `DesensitizeMeta` 传给它。
处理器决定如何使用这些参数，框架不会再执行一次内置脱敏。

以 `13812348000` 为例，下表使用静态导入的枚举常量：

| 注解 | 结果 | 原因 |
|---|---|---|
| `@Desensitize(rule = MOBILE)` | `138****8000` | 手机号规则 |
| `@Desensitize(rule = MOBILE, prefixKeep = 2, suffixKeep = 1)` | `13********0` | 保留位数覆盖手机号规则 |
| `@Desensitize(suffixKeep = 4)` | `*******8000` | 只保留末尾 |
| `@Desensitize(rule = HIDE, prefixKeep = 1)` | 配置异常 | 无处理器时，`HIDE` 和 `PASSWORD` 禁止与保留位数混用 |
| `@Desensitize(handler = MyHandler.class, rule = MOBILE, prefixKeep = 2)` | `1###` | 下文的 `MyHandler` 固定取首字符并追加三个 `#` |
| `@Desensitize` | `***********` | 默认全遮蔽 |

更多边界情况和读取参数的处理器示例见[使用文档 §4.4](DOCUMENTATION.md#44-自定义脱敏)。

### 自定义脱敏的三种方式

```java
// 1. 自定义保留位数
@Desensitize(prefixKeep = 2, suffixKeep = 2)
private String secret;              // abcdefgh → ab****gh

// 2. 自定义遮蔽字符
@Desensitize(rule = DesensitizeRule.MOBILE, maskChar = '#')
private String mobile;              // 138####8000

// 3. 完全自定义处理器
@Desensitize(handler = MyMasker.class)
private String custom;

public class MyMasker implements DesensitizeHandler {
    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        return plain.substring(0, 1) + "###";
    }
}
```

### 自定义脱敏

```java
public class MyHandler implements DesensitizeHandler {
    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        return plain.substring(0, 1) + "###";
    }
}

@Desensitize(handler = MyHandler.class)
private String secret;
```

---

## 支持的数据形态

- 单个实体、任意 POJO
- `List` / `Set` / 数组
- `Map`（含 `@Param` 生成的 `ParamMap`）
- 多级嵌套实体
- 无泛型集合
- 循环引用（`IdentityHashMap` 环检测，不会栈溢出）
- MyBatis-Plus 的 `ParamMap{et, ew}`（递归 `et`，跳过 `ew`）

---

## 内置加密算法

| 算法 | 名称 | IV | 等值查询 | 完整性校验 | 适用 |
|---|---|---|---|---|---|
| SM4-CBC | `SM4CBC` | 随机 | ❌ | ❌ | **默认**，国密合规 |
| SM4 确定性 | `SM4DET` | 明文派生 | ✅ | ❌ | 需按它查询/唯一索引 |
| AES-256-GCM | `AESGCM` | 随机 | ❌ | ✅ | 需防篡改，非国密场景 |
| AES-128/192-GCM | `AES128GCM`、`AES192GCM` | 随机 | ❌ | ✅ | JCE |
| ChaCha20-Poly1305 | `CHACHA20POLY1305` | 随机 | ❌ | ✅ | JCE 或 BC |
| AES-256-GCM-SIV | `AESGCMSIV` | 随机或明文派生 | ✅ | ✅ | 可查询字段 |
| AES-256-CCM、SM4 | `AESCCM`、`SM4GCM`、`SM4CCM` | 随机 | ❌ | ✅ | 扩展模式 |
| 其他分组算法 | `CAMELLIAGCM`、`ARIAGCM`、`TWOFISHGCM`、`SEEDGCM` | 随机 | ❌ | ✅ | 扩展模式 |

Starter 按运行环境自动注册。完整启用 14 个预设请参阅[扩展加密算法](DOCUMENTATION.md#扩展加密算法)，默认仍为 SM4CBC。

```java
@Encrypt                                    // 用全局默认算法（SM4CBC）
private String idCard;

@Encrypt(algorithm = "AESGCM")              // 指定算法
private String extra;

@Encrypt(query = QueryMode.EQUAL)           // 确定性加密，可用明文等值查询
private String accountNo;
```

GCM 的完整性校验有实际价值：密文被篡改时会抛异常，而不是解出乱码。

### 自定义加密算法

实现 `CryptoAlgorithm` 并注册为 Spring Bean，即可在 `@Encrypt(algorithm = "你的名字")` 中使用：

```java
@Component
public class HsmAlgorithm implements CryptoAlgorithm {
    @Override public String name() { return "HSM_AES"; }
    @Override public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) { ... }
    @Override public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) { ... }
    @Override public int ivLength() { return 16; }
    @Override public int keyLength() { return 32; }
    @Override public boolean deterministic() { return false; }
}
```

同名算法会覆盖内置实现，因此也可以替换默认的 SM4。

---

## 类型处理器（另一种接入方式）

不想改实体、只能在 Mapper 声明时用 TypeHandler：

```java
// 实体完全不用加注解
public class Account {
    private String cardNo;
    private Long secretId;
}

// Mapper 里声明
@Insert("INSERT INTO t_account(card_no, secret_id) VALUES("
    + "#{cardNo, typeHandler=com.aoizz.jncrypt.tk.EncryptStringTypeHandler}, "
    + "#{secretId, typeHandler=com.aoizz.jncrypt.tk.EncryptLongTypeHandler})")
int insert(Account a);

@Select("SELECT card_no, secret_id FROM t_account WHERE id = #{id}")
@Results({
    @Result(column = "card_no", property = "cardNo",
            typeHandler = EncryptStringTypeHandler.class),
    @Result(column = "secret_id", property = "secretId",
            typeHandler = EncryptLongTypeHandler.class)
})
Account selectById(@Param("id") Long id);
```

内置两个：`EncryptStringTypeHandler`、`EncryptLongTypeHandler`。
自定义只需继承 `AbstractCryptTypeHandler<T>` 实现两个方法。

> ⚠️ **不要对同一字段同时用注解和 TypeHandler**，会重复加解密。
> 引擎有密文前缀判定兜底（已加密的值会跳过），但仍建议只选一种方案。

---

## SPI 扩展点

| 接口 | 用途 |
|---|---|
| `CryptoAlgorithm` | 自定义加密算法（HSM、国密卡、其它对称算法） |
| `KeyProvider` | 密钥来源（KMS / Vault / 多租户） |
| `DesensitizeHandler` | 自定义脱敏规则 |

所有实现注册为 Spring Bean 即可生效。

---

## 配置项

```yaml
jncrypt:
  enabled: true

  desensitize:
    fail-strategy: THROW
    enabled: true
    copy-on-read: true         # 关闭会污染一级缓存，慎用
    max-depth: 8
    mask-char: '*'
    ignore-packages: []        # 额外不递归进入的包

  crypto:
    enabled: true
    algorithm: SM4CBC
    key: ${JNCRYPT_KEY}
    key-version: v1
    legacy-keys:               # 历史解密及显式跨版本等值查询
      v0: ${JNCRYPT_LEGACY_KEY}
    fail-strategy: THROW
    decrypt-fail-strategy: 'NULL'

  mybatis:
    intercept-write: true
    exclude-statements: []     # 精确跳过的 statementId
    exclude-patterns: []       # 正则跳过
    include-patterns: []       # 若非空，只处理命中的
```

---

### 失败策略与密钥轮换

升级注意：加密和脱敏默认改为 `THROW`；未指定解密策略时跟随加密策略。YAML 中请给 'NULL' 加引号。

| 配置值 | 加密或查询参数失败 | 实体解密失败 | 脱敏处理器异常 |
|---|---|---|---|
| THROW | 中止 SQL，恢复参数 | 抛错 | 抛错 |
| 'NULL' | 字段或绑定参数置空 | 置空 | 字段置空 |
| RETURN_ORIGINAL | 使用明文，可能明文落库 | 实体置空，直接调用引擎返回输入密文 | 原文返回，可能泄露敏感信息 |

策略按字段生效。空值可能影响动态 SQL 或违反非空约束；不希望改变查询条件时应使用 THROW。启动自检、反射及 SQL 执行错误不会按明文降级。

普通等号查询只使用主密钥。轮换期间对 EQUAL 字段调用 `engine.encryptForEquality(明文, 算法名或 null)`，将返回列表通过 MyBatis foreach 绑定到 IN，参见 sample-basic 的 selectByAccountCandidates。自定义 KeyProvider 应覆写 queryKeys() 返回主密钥和历史密钥。该方法不改写已有 SQL；不同版本的密文无法靠单列唯一索引保证明文唯一，移除旧密钥前应迁移历史数据并检查重复值。

## 多数据库适配

通过 `jncrypt.mybatis.database-type` 可选启用 MyBatis 数据库标识，支持 AUTO 或显式指定；不配置则保留既有行为。实测范围、驱动、Docker 复跑方法及限制见[数据库兼容性报告](compat/database/README.md)。

## 已知限制

| 场景 | 支持 | 说明 |
|---|---|---|
| 等值查询 `where col = ?` | ✅ | 需 `@Encrypt(query = EQUAL)` |
| 唯一索引 | ✅ | 同上 |
| 前缀模糊 `like '138%'` | ❌ | 需 SQL 改写，规划 v1.x |
| 范围 / 排序 / 聚合 | ❌ | 密文无序 |
| [`Cursor` 流式查询](DOCUMENTATION.md#流式查询) | ✅ | 迭代时逐条解密、脱敏，需 MyBatis 提供 `queryCursor` |
| `ResultHandler` 回调 | ✅ | 回调前逐条处理，支持 `stop()` |
| `JdbcTemplate` 直连 | ❌ | 不走 MyBatis 插件 |

### 上线前必查

1. **列宽**：SM4-CBC 下 18 位身份证 → IV(16) + CT(32) = 48 字节 → base64 约 64 字符 + 前缀约 20 字符 ≈ 84 字符。**字符串列按明文 4 倍预留，或直接用 `TEXT`**，否则第一张表就 `Data too long`。

2. **失败策略**：`RETURN_ORIGINAL` 保证密钥临时异常时不炸业务，但它同样意味着**密钥永久配错时系统会静默以明文读写**。启动自检已经把这种情况挡在启动阶段，仍需接入失败计数指标：

   ```java
   cryptoEngine.decryptFailures();   // 建议上报到监控
   ```

3. **明文驻留内存**：解密后的对象在堆里是明文，`toString()` 会进日志、`ObjectMapper` 会序列化。这是「存储安全」方案，不是「内存安全」方案。敏感实体建议覆写 `toString()`。

4. **与其它拦截器的顺序**：MyBatis 的 `Plugin.wrap` 是嵌套代理，**后注册的在最外层先执行**。与分页、MP 租户/数据权限插件共存时需验证相对顺序。

---

## 模块结构

```
jncrypt/
├── jncrypt-core                    核心：注解、对象图遍历、脱敏、加解密、拦截器（无 Spring 依赖）
├── jncrypt-spring-boot-starter     自动装配
└── jncrypt-samples/
    └── sample-basic                H2 + Spring Boot 可运行示例
```

`jncrypt-core` 不依赖 Spring，可脱离 Spring 直接使用。

---

## 测试

### 覆盖率门槛

在仓库根目录使用 PowerShell 7、JDK 17 和 Maven。先启动本地样例 MySQL，等待数据库就绪。**示例会清表，禁止使用业务库**。以下命令在新终端中生成独立库名；测试用户需要建库权限。

```powershell
docker compose -f jncrypt-samples/sample-basic/docker-compose.yml up -d
$db = 'jncrypt_run_' + [guid]::NewGuid().ToString('N')
$env:SPRING_DATASOURCE_URL = "jdbc:mysql://127.0.0.1:13306/$($db)?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
Write-Output $db
./coverage.ps1
```

脚本执行 clean 和全量常规测试，用独立 JaCoCo 数据文件统计 Core 与 Starter 的全部生产类（不把测试和样例代码计入分母）。合计行覆盖率低于 95% 或分支覆盖率低于 85% 时失败。查看 `target/coverage/html/index.html` 或 `target/coverage/summary.csv`。完成后自行确认并清理输出的测试库。推送与 PR 工作流使用独立 MySQL 服务运行相同脚本。

### 额外回归

以下验证独立于覆盖率报告，分别需要 Docker 和 JDK 17。数据库检查会拉起临时容器，结束时清理；Boot 3 命令仅测试装配与转换器，不包含 Boot 2 的 javax 实体集成测试。

```powershell
./compat/database/docker.ps1 -Database POSTGRESQL,ORACLE
mvn -pl :jncrypt-spring-boot-starter -am '-Dspring-boot.version=3.3.5' '-Dtest=ConfigurationTest,JpaConverterBoundaryTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

百万行测试默认跳过，按[受限堆复测](DOCUMENTATION.md#mysql-百万行复测)单独运行，避免 JaCoCo 影响压测数据。

```bash
mvn test
```

覆盖：

- SM4 标准向量（GB/T 32907，含一百万次迭代）
- SM3 标准向量（GB/T 32905）
- 加解密往返、幂等、确定性、密钥轮换、篡改检测
- 端到端：H2 真实库验证**入库确为密文**、查询确为明文、主键回填、原对象引用不变、缓存不被污染
- Spring Boot 自动装配全链路

### 真实环境联调（MySQL 8.4）

```bash
# 1. 起库
docker run -d --name jncrypt-mysql \
  -e MYSQL_ROOT_PASSWORD=jncrypt123 -e MYSQL_DATABASE=jncrypt \
  -p 13306:3306 mysql:8.4 \
  --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci

# 2. 起应用
cd jncrypt-samples/sample-basic
mvn spring-boot:run -Dspring-boot.run.profiles=mysql

# 3. 跑验证：对运行中的应用发 HTTP 请求，并直连 MySQL 查原始存储值
python verify-live.py
```

`verify-live.py` 验证 23 项，核心是三件事：业务层传明文 → **库中确为密文** → 接口返回解密后的脱敏值；以及确定性加密能用明文查。

---

## 许可

待定。

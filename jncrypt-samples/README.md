# 示例工程

两个模块，各司其职：

| 模块 | 内容 | 测试数 |
|---|---|---|
| `sample-basic` | 基础用法：注解 + MyBatis-Plus + MySQL | 37 |
| `sample-extension` | 扩展用法：自定义算法 / 脱敏 / 密钥 / TypeHandler | 17 |

完整文档见 [../DOCUMENTATION.md](../DOCUMENTATION.md)。

---

## 快速开始

```bash
# 1. 起 MySQL（自动建库建表）
cd sample-basic
docker compose up -d

# 2. 等容器变健康
docker compose ps      # 看到 (healthy)

# 3. 跑测试
mvn test
```

`sample-extension` 用同一个 MySQL 容器的另一个库（`jncrypt_ext`），不用重复起容器：

```bash
cd ../sample-extension
mvn test
```

---

## sample-basic —— 基础用法

演示「引入依赖 + 打注解」的全部能力。

### 实体定义

```java
@TableName("t_user")
public class User {
    @TableId(type = IdType.AUTO)
    private Long id;

    @Desensitize(rule = DesensitizeRule.CHINESE_NAME)
    private String name;            // 张三丰 → 张**

    @Desensitize(rule = DesensitizeRule.MOBILE)
    private String mobile;          // 13812348000 → 138****8000

    @Encrypt
    @Desensitize(rule = DesensitizeRule.ID_CARD)
    private String idCard;          // 库中密文 → 110***********1234

    @Encrypt
    @Desensitize(rule = DesensitizeRule.EMAIL)
    private String email;

    @Encrypt(query = QueryMode.EQUAL)
    private String accountNo;       // 可 where 等值查询

    @Encrypt
    private String remark;          // 只加密不脱敏，返回完整明文

    private Integer age;            // 无策略
}
```

### 测试分组

| 测试类 | 数量 | 覆盖 |
|---|---|---|
| `EncryptTest` | 7 | 入库加密、出库解密、原对象保持明文、主键回填 |
| `DesensitizeTest` | 7 | 库里明文、接口脱敏、加密+脱敏顺序 |
| `QueryTest` | 10 | 哪些能查、哪些不能查（含 3 种 Wrapper） |
| `EdgeCaseTest` | 7 | 空值、中文 emoji、密文损坏、历史数据、列宽实测 |
| `ApiTest` | 6 | HTTP 端到端全链路 |

**建议先看 `BaseIntegrationTest`** —— 里面的 `raw()` 方法绕过 MyBatis 直连查库，
是判断"加密是否真的生效"的唯一可信手段。

### 启动应用

```bash
mvn spring-boot:run
```

```bash
curl -X POST http://localhost:8080/users \
  -H "Content-Type: application/json; charset=utf-8" \
  -d '{"name":"张三丰","mobile":"13812348000","idCard":"110101199001011234",
       "email":"zhangsanfeng@example.com","accountNo":"DEMO-001",
       "remark":"需要加密的备注","age":30}'

curl http://localhost:8080/users/1
```

---

## sample-extension —— 扩展用法

四种扩展方式，每种一个可运行类。

### 1. 自定义加密算法

见 `crypto/XorAlgorithm.java`（教学用）与 `crypto/AesCbcAlgorithm.java`（真实可用）。

```java
@Component
public class AesCbcAlgorithm implements CryptoAlgorithm {

    @Override public String name() { return "AESCBC"; }

    @Override
    public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE,
               new SecretKeySpec(key.keyUnsafe(), "AES"),
               new IvParameterSpec(iv));
        return c.doFinal(plain);
    }

    @Override public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) { ... }
    @Override public int ivLength() { return 16; }
    @Override public int keyLength() { return 16; }
    @Override public boolean deterministic() { return false; }
}
```

用法：

```java
@Encrypt(algorithm = "AESCBC")
private String field;
```

| 方法 | 要求 |
|---|---|
| `name()` | 唯一；与内置同名会**覆盖**内置 |
| `ivLength()` | IV 字节数；0 表示不用 IV |
| `keyLength()` | 密钥字节数；引擎会把任意长度密钥归一化到此长度 |
| `deterministic()` | true 时同明文恒得同密文，支持等值查询 |

**必须无状态、线程安全**——同一实例被并发调用。

### 2. 自定义脱敏规则

三个示例，覆盖三种典型场景：

| 类 | 场景 | 效果 |
|---|---|---|
| `desensitize/CustomMaskHandler` | 按注解参数保留首尾 | `ab****gh` |
| `desensitize/KeepLastFourHandler` | 只保留后 4 位 | `**************1234` |
| `desensitize/UsernameMaskHandler` | 按长度分档 | `a***e` |

```java
public class KeepLastFourHandler implements DesensitizeHandler {
    @Override
    public String mask(String plain, DesensitizeMeta meta) {
        char mask = meta.maskChar();
        if (plain.length() <= 4) {
            return repeat(mask, plain.length());
        }
        return repeat(mask, plain.length() - 4)
                + plain.substring(plain.length() - 4);
    }
}
```

用法：

```java
@Desensitize(handler = KeepLastFourHandler.class)
private String certNo;
```

| 要求 | 说明 |
|---|---|
| 无参构造方法 | 组件反射实例化并缓存 |
| 无状态、线程安全 | 同一实例被并发调用 |
| 不能返回 null | 会被当作空串 |
| 抛异常不中断业务 | 保留原值并记录 WARN |

### 3. 自定义密钥来源

见 `key/InMemoryKmsKeyProvider.java`。

```java
@Component
@Primary
public class InMemoryKmsKeyProvider implements KeyProvider {

    @Override
    public KeyEntry primary() {
        return keys.get("v2");          // 新数据用 v2 加密
    }

    @Override
    public KeyEntry byVersion(String version) {
        return keys.get(version);       // 历史版本仍可解密
    }

    @Override
    public boolean supportsRotation() {
        return true;
    }
}
```

`@Primary` 会覆盖组件默认的 `StaticKeyProvider`。

**关键点**：`byVersion` 必须能返回**所有仍在库中的版本**，否则旧数据解不开。

### 4. 类型处理器

见 `handler/EncryptDateTypeHandler.java`。

```java
public class EncryptDateTypeHandler extends AbstractCryptTypeHandler<Date> {

    public EncryptDateTypeHandler() {
        super(Date.class);
    }

    @Override
    protected String toStringValue(Date value) {
        return String.valueOf(value.getTime());   // 用时间戳，避免时区差异
    }

    @Override
    protected Date fromString(String text) {
        return text == null || text.isEmpty() ? null : new Date(Long.parseLong(text));
    }
}
```

在 Mapper 上声明，实体**不需要任何注解**：

```java
@Result(column = "birthday", property = "birthday",
        typeHandler = EncryptDateTypeHandler.class)
```

| 方案 | 需要改实体 | 作用范围 | 支持类型 |
|---|---|---|---|
| `@Encrypt` 注解 | 是 | 整个应用 | String / 基本类型包装类 |
| TypeHandler | 否 | 声明它的 statement | 任意（自己实现转换） |

> ⚠️ **不要对同一字段同时用注解和 TypeHandler**，会重复加解密。

### 测试分组

| 测试 | 验证什么 |
|---|---|
| `customAlgorithmRegistered` | 自定义算法出现在已注册列表 |
| `xorAlgorithmUsedForField` | 密文前缀确实是 `ENC$1$XOR$` |
| `aesAlgorithmUsedForField` | 密文前缀确实是 `ENC$1$AESCBC$` |
| `multipleAlgorithmsCoexist` | 同一实体内多算法并存 |
| `customUsernameMask` 等 4 个 | 三种自定义脱敏 + 自定义遮蔽字符 |
| `customKeyProviderUsesPrimary` | 密文中带 v2 版本号 |
| `typeHandlerEncryptsDate` | Date 加密入库、解密还原 |
| `typeHandlerWorksWithoutAnnotation` | 反射确认实体确实没有注解 |
| `algorithmAndMaskCombined` | 自定义算法 + 自定义脱敏组合生效 |

### 启动应用

```bash
mvn spring-boot:run      # 端口 8081
```

```bash
# 查看已注册的算法（验证自定义算法生效）
curl http://localhost:8081/ext/algorithms

# 新增
curl -X POST http://localhost:8081/ext/users \
  -H "Content-Type: application/json; charset=utf-8" \
  -d '{"loginName":"alice","idCard":"110101199001011234",
       "aesField":"secret","accountNo":"EXT-001",
       "mobile":"13812348000","secret":"abcdefgh"}'

# 查询（看自定义脱敏效果）
curl http://localhost:8081/ext/users/1
```

---

## 目录结构

```
jncrypt-samples/
├── sample-basic/
│   ├── docker-compose.yml
│   ├── src/main/java/com/aoizz/jncrypt/sample/
│   │   ├── SampleApplication.java
│   │   ├── entity/User.java              ← 全部策略在注解里
│   │   ├── mapper/UserMapper.java
│   │   └── controller/UserController.java
│   ├── src/main/resources/
│   │   ├── schema.sql                    ← 含列宽说明与索引
│   │   └── application.yml
│   └── src/test/java/.../                ← 37 个测试
│
└── sample-extension/
    ├── src/main/java/com/aoizz/jncrypt/sample/extension/
    │   ├── ExtensionApplication.java
    │   ├── crypto/
    │   │   ├── XorAlgorithm.java         ← 自定义算法（教学）
    │   │   └── AesCbcAlgorithm.java      ← 自定义算法（真实可用）
    │   ├── desensitize/
    │   │   ├── CustomMaskHandler.java    ← 自定义保留首尾
    │   │   ├── KeepLastFourHandler.java  ← 自定义只保留后 4
    │   │   └── UsernameMaskHandler.java  ← 自定义按长度分档
    │   ├── key/
    │   │   └── InMemoryKmsKeyProvider.java  ← 自定义密钥来源
    │   ├── handler/
    │   │   └── EncryptDateTypeHandler.java  ← 自定义 TypeHandler
    │   ├── entity/ExtUser.java
    │   ├── mapper/ExtUserMapper.java
    │   └── controller/ExtensionController.java
    └── src/test/java/.../                ← 17 个测试
```

---

## 常见问题

**Q: 测试报连不上数据库？**

```bash
docker compose ps
docker compose restart
```

**Q: sample-extension 报表不存在？**

它用同一个 MySQL 容器的 `jncrypt_ext` 库。先确认容器在跑：

```bash
docker ps | grep mysql
```

表会在应用启动时自动创建（`spring.sql.init`）。

**Q: 想换数据库？**

改 `application.yml` 的 `spring.datasource`，并把 `schema.sql` 里的
`AUTO_INCREMENT` 改成对应方言（PG 用 `GENERATED BY DEFAULT AS IDENTITY`）。

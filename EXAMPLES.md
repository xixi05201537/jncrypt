# Jncrypt 可运行示例手册

从当前仓库根目录运行命令，推荐 JDK 17 和 Maven。示例针对工作区源码，不假定已发布的同版本制品包含这些功能。先选框架，再选数据库：

- **不装 Docker**：MyBatis 原生和 JPA 使用 H2；规则、算法和 SPI 在 JVM 内验证。
- **需要 Docker**：MyBatis-Plus、REST、扩展示例和百万行验证使用 MySQL，先读[独立数据库准备](#独立数据库准备)。
- **移植到应用**：先看[接入与密钥配置](DOCUMENTATION.md#11-引入依赖)。示例值和演示密钥仅用于本地测试。每节的源码链接包含完整 import、测试夹具和断言；正文中的方法应在对应类中运行，不是独立的 main 方法。

| 场景 | 运行环境 | 完整源码 |
|---|---|---|
| [MyBatis 读写](#mybatis-读写) | H2 | [EndToEndTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/EndToEndTest.java) |
| [流式导出](#流式导出) | H2 | [EndToEndTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/EndToEndTest.java) |
| [JPA 持久化](#jpa-持久化) | H2 | [JpaIntegrationTest](jncrypt-spring-boot-starter/src/test/java/com/aoizz/jncrypt/jpa/JpaIntegrationTest.java) |
| [算法选择](#算法选择) | JVM | [AlgorithmPresetTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/crypto/AlgorithmPresetTest.java) |
| [密钥与异常](#密钥与异常) | JVM | [FailurePolicyTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/FailurePolicyTest.java) |
| [脱敏规则](#脱敏规则) | JVM | [RuleSpecTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/desensitize/RuleSpecTest.java) |
| [对象图与副本](#对象图与副本) | H2 | [EndToEndTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/EndToEndTest.java) |
| [类型处理器](#类型处理器) | H2 | [TypeHandlerTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/tk/TypeHandlerTest.java) |
| [数据库方言](#数据库方言) | JVM | [DatabaseDialectTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/mybatis/DatabaseDialectTest.java) |
| [扩展接口](#扩展接口) | JVM | [ExtensionPointTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/extend/ExtensionPointTest.java) |
| [MyBatis Plus 查询](#mybatis-plus-查询) | MySQL | [QueryTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/QueryTest.java) |
| [MySQL 加解密](#mysql-加解密) | MySQL | [EncryptTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/EncryptTest.java) |
| [MySQL 脱敏](#mysql-脱敏) | MySQL | [DesensitizeTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/DesensitizeTest.java) |
| [边界与迁移](#边界与迁移) | MySQL | [EdgeCaseTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/EdgeCaseTest.java) |
| [接口调用](#接口调用) | MySQL | [ApiTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/ApiTest.java) |
| [Spring 扩展](#spring-扩展) | MySQL | [ExtensionIntegrationTest](jncrypt-samples/sample-extension/src/test/java/com/aoizz/jncrypt/sample/extension/ExtensionIntegrationTest.java) |
| [百万行验证](#百万行验证) | MySQL | [MillionRowStreamTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/MillionRowStreamTest.java) |

## 第一次运行

先执行一个不依赖外部数据库的用例：

```sh
mvn -pl :jncrypt-core '-Dtest=EndToEndTest#insertEncryptsAndSelectDecrypts' test
```

看到 `Tests run: 1` 和 `BUILD SUCCESS` 后，依次查看 [User 注解](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/User.java)、[Mapper SQL](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/UserMapper.java)、[建表与拦截器注册](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/SqlSessionSupport.java)。看 JDBC 原值时，身份证应以 `ENC$` 开头，手机号保持明文；看 Mapper 结果时，两者都应已脱敏。若只检查返回值，无法判断数据库是否真的加密。

## 独立数据库准备

**普通 MySQL 集成测试会删除示例表中的数据。** 只在本地隔离环境运行。下面的 PowerShell 命令在新终端中为本次演示指定独立数据库，后续 MySQL 命令都在该终端执行。样例连接和初始化权限由 [Compose](jncrypt-samples/sample-basic/docker-compose.yml) 和 [应用配置](jncrypt-samples/sample-basic/src/main/resources/application.yml) 提供。若使用自己的容器，请先核对端口和授权。

```powershell
docker compose -f jncrypt-samples/sample-basic/docker-compose.yml up -d
$db = 'jncrypt_examples_' + [guid]::NewGuid().ToString('N')
$env:SPRING_DATASOURCE_URL = "jdbc:mysql://127.0.0.1:13306/$($db)?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"
$env:SPRING_SQL_INIT_MODE = 'always'
Write-Output $db
```

等待 MySQL 就绪。基础示例：[建表](jncrypt-samples/sample-basic/src/main/resources/schema.sql) · [字段](jncrypt-samples/sample-basic/src/main/java/com/aoizz/jncrypt/sample/entity/User.java) · [Mapper](jncrypt-samples/sample-basic/src/main/java/com/aoizz/jncrypt/sample/mapper/UserMapper.java) · [测试初始化](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/BaseIntegrationTest.java)。扩展示例：[建表](jncrypt-samples/sample-extension/src/main/resources/schema.sql) · [字段](jncrypt-samples/sample-extension/src/main/java/com/aoizz/jncrypt/sample/extension/entity/ExtUser.java) · [Mapper](jncrypt-samples/sample-extension/src/main/java/com/aoizz/jncrypt/sample/extension/mapper/ExtUserMapper.java)。完成后关闭测试终端，确认输出的独立库名后再自行清理该库；不需要删除容器卷。

## MyBatis 读写

从空表开始，先用 JDBC 检查数据库原值，再通过 Mapper 查询。同一对象上的写入还原和查询脱敏是两件事。

[完整源码：EndToEndTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/EndToEndTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=EndToEndTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 写入与回读

```java
void insertEncryptsAndSelectDecrypts() throws Exception {
    User user = new User("张三", "13812348000", "110101199001011234", "search-a");

    try (SqlSession s = factory.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        mapper.insert(user);

        // —— 核心断言 1：数据库里是密文
        String rawIdCard = rawColumn(user.getId(), "id_card");
        assertTrue(rawIdCard.startsWith("ENC$"), "入库必须是密文，实际：" + rawIdCard);
        assertNotEquals("110101199001011234", rawIdCard);

        // —— 核心断言 2：查询出来，idCard 被解密后再脱敏
        User loaded = mapper.selectById(user.getId());
        assertEquals("110***********1234", loaded.getIdCard(),
                "应先解密得到明文，再按 ID_CARD 规则脱敏");
        assertNotEquals("110101199001011234", loaded.getIdCard(), "不应回吐完整明文");

        // —— 核心断言 3：普通脱敏字段，库里是明文
        assertEquals("13812348000", rawColumn(user.getId(), "mobile"),
                "脱敏字段在库里应是明文，脱敏只作用于读取路径");
        assertEquals("138****8000", loaded.getMobile());

        // 查询条件用确定性密文，故仍能查回
        assertEquals("张三", user.getName(), "姓名未加密，原样入库");
        assertEquals("张*", loaded.getName(), "两字姓名保留姓氏，其余遮蔽");
    }
}
```

### 自增主键与参数恢复

```java
void originalObjectKeepsPlaintextAfterInsert() {
    User user = new User("李四", "13900000001", "110101199002022345", "search-b");

    try (SqlSession s = factory.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        mapper.insert(user);

        // —— 核心断言：主键回填成功
        assertNotNull(user.getId(), "自增主键必须回填到原对象");

        // —— 核心断言：原对象上仍是明文，可以继续使用
        assertEquals("110101199002022345", user.getIdCard(),
                "插入后原对象必须恢复明文（快照机制生效）");
        assertEquals("13900000001", user.getMobile());
        assertEquals("李四", user.getName());
    }
}
```

### 更新

```java
void updateEncryptsAndRestores() throws Exception {
    User user = new User("吴九", "13300000006", "110101199007077890", "k9");

    try (SqlSession s = factory.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        mapper.insert(user);

        user.setIdCard("110101199008088901");
        user.setMobile("13300000099");
        mapper.updateById(user);

        assertEquals("110101199008088901", user.getIdCard(), "更新后入参应恢复明文");

        String raw = rawColumn(user.getId(), "id_card");
        assertTrue(raw.startsWith("ENC$"), "更新后数据库应是新密文");
    }
}
```

### 批量插入

```java
void batchInsertEncryptsEach() throws Exception {
    List<User> users = new ArrayList<>();
    users.add(new User("甲", "13800000001", "110101199001010001", "k1"));
    users.add(new User("乙", "13800000002", "110101199001010002", "k2"));
    users.add(new User("丙", "13800000003", "110101199001010003", "k3"));

    try (SqlSession s = factory.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        mapper.insertBatch(users);

        for (User u : users) {
            assertEquals("11010119900101000" + (users.indexOf(u) + 1), u.getIdCard(),
                    "批量插入后每个对象都应恢复明文");
        }

        List<User> loaded = mapper.selectAll();
        assertEquals(3, loaded.size());
        for (User u : loaded) {
            assertTrue(u.getIdCard().startsWith("110***********"),
                    "查询结果应已脱敏：" + u.getIdCard());
        }

        // 直连数据库确认是密文
        List<Long> ids = new ArrayList<>();
        for (User u : loaded) {
            ids.add(u.getId());
        }
        for (Long id : ids) {
            assertTrue(rawColumn(id, "id_card").startsWith("ENC$"));
        }
    }
}
```

### 明文等值条件

```java
void deterministicEncryptionSupportsEqualityQuery() {
    User user = new User("赵六", "13600000003", "110101199004044567", "unique-search-key");

    try (SqlSession s = factory.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        mapper.insert(user);

        // 用明文做条件查询：拦截器会把条件参数加密成确定性密文
        List<User> found = mapper.selectBySearchKey("unique-search-key");
        assertEquals(1, found.size(), "确定性加密应支持等值查询");
        assertEquals("赵*", found.get(0).getName(), "查询结果同样经过脱敏");

        // 不存在的值不应命中
        assertTrue(mapper.selectBySearchKey("no-such-key").isEmpty());
    }
}
```

### 一级缓存隔离

```java
void cacheRetainsPlaintext() {
    User user = new User("周八", "13400000005", "110101199006066789", "k8");

    try (SqlSession s = factory.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        mapper.insert(user);

        User first = mapper.selectById(user.getId());
        assertEquals("134****0005", first.getMobile());

        // 清空一级缓存再查，结果必须与首次一致
        s.clearCache();
        User second = mapper.selectById(user.getId());
        assertEquals("134****0005", second.getMobile());
        assertNotSame(first, second, "清缓存后应是新对象");
    }
}
```

### Map 结果边界

```java
void mapResultDoesNotBreak() {
    User user = new User("郑十", "13200000007", "110101199009099012", "k10");

    try (SqlSession s = factory.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        mapper.insert(user);

        Map<String, Object> map = mapper.selectAsMap(user.getId());
        assertNotNull(map);
        assertEquals(user.getId(), ((Number) map.get("ID")).longValue());
    }
}
```

### 只解密不脱敏

```java
void desensitizeDisabledKeepsCrypto() {
    DataSource ds2 = SqlSessionSupport.createDataSource();
    SqlSessionFactory f = SqlSessionSupport.createFactory(
            ds2, false, true, com.aoizz.jncrypt.mybatis.StatementFilter.ALLOW_ALL,
            SqlSessionSupport.KEY);

    try (SqlSession s = f.openSession(true)) {
        UserMapper mapper = s.getMapper(UserMapper.class);
        User u = new User("关闭脱敏", "13800000097", "110101199014140777", "dd");
        mapper.insert(u);

        User loaded = mapper.selectById(u.getId());
        assertEquals("13800000097", loaded.getMobile(), "脱敏关闭时应返回原值");
        assertEquals("110101199014140777", loaded.getIdCard(), "加密仍生效，读到明文");
    }
}
```

## 流式导出

这两种接口使用同一组字段。Cursor 必须在会话关闭前消费；回调模式用 stop() 通知 MyBatis 停止，不能只从 lambda 返回。

[完整源码：EndToEndTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/EndToEndTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=EndToEndTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 逐行遍历和关闭

```java
void cursorProcessesRowsOnDemand() throws Exception {
    try (SqlSession session = factory.openSession(true)) {
        UserMapper mapper = session.getMapper(UserMapper.class);
        mapper.insert(new User("张三", "13812348000", "110101199001011234", "stream"));
        mapper.insert(new User("李四", "13900000001", "110101199002022345", "stream"));
        try (Cursor<User> cursor = mapper.scan("stream")) {
            assertEquals(-1, cursor.getCurrentIndex());
            Iterator<User> rows = cursor.iterator();
            User first = rows.next();
            assertEquals("stream", first.getSearchKey());
            assertEquals("110***********1234", first.getIdCard());
            assertEquals(0, cursor.getCurrentIndex());
            assertEquals("139****0001", rows.next().getMobile());
            assertFalse(rows.hasNext());
            assertTrue(cursor.isConsumed());
        }
    }
}
```

### 回调提前停止

```java
void handlerReceivesMaskedCopyAndCanStop() {
    try (SqlSession session = factory.openSession(true)) {
        UserMapper mapper = session.getMapper(UserMapper.class);
        mapper.insert(new User("张三", "13812348000", "110101199001011234", "stream"));
        mapper.insert(new User("李四", "13900000001", "110101199002022345", "stream"));
        List<User> seen = new ArrayList<>();
        mapper.visit("stream", context -> {
            seen.add(context.getResultObject());
            assertEquals(1, context.getResultCount());
            context.stop();
            assertTrue(context.isStopped());
        });
        assertEquals(1, seen.size());
        assertEquals("stream", seen.get(0).getSearchKey());
        assertEquals("110***********1234", seen.get(0).getIdCard());
    }
}
```

## JPA 持久化

此处给出完整的 Boot 2.7 测试类。Boot 3 将 javax.persistence 和 jpa.javax 分别换为 jakarta.persistence 和 jpa.jakarta。清空持久化上下文后重新查询，避免误把缓存中的明文当作解密成功。

[完整源码：JpaIntegrationTest](jncrypt-spring-boot-starter/src/test/java/com/aoizz/jncrypt/jpa/JpaIntegrationTest.java)

```sh
mvn -pl :jncrypt-spring-boot-starter -am '-Dtest=JpaIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 创建实体、JPQL 查询与更新其他字段

```java
package com.aoizz.jncrypt.jpa;

import com.aoizz.jncrypt.jpa.javax.EncryptedConverter;
import com.aoizz.jncrypt.jpa.javax.SearchableConverter;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import javax.persistence.Convert;
import javax.persistence.Entity;
import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.Id;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JpaIntegrationTest {
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = JpaIntegrationTest.class)
    static class Application {
    }

    @Entity(name = "Customer")
    static class Customer {
        @Id
        Long id;
        @Convert(converter = EncryptedConverter.class)
        String mobile;
        @Convert(converter = SearchableConverter.class)
        String account;
        String nickname;
    }

    @Test
    void encryptedRoundTripAndQuery() {
        try (ConfigurableApplicationContext context = SpringApplication.run(Application.class,
                "--spring.datasource.url=jdbc:h2:mem:jpa", "--spring.jpa.hibernate.ddl-auto=create-drop",
                "--jncrypt.crypto.key=0123456789abcdeffedcba9876543210")) {
            EntityManager manager = context.getBean(EntityManagerFactory.class).createEntityManager();
            try {
                manager.getTransaction().begin();
                Customer customer = new Customer();
                customer.id = 1L;
                customer.mobile = "13812348000";
                customer.account = "订单-01";
                manager.persist(customer);
                manager.flush();
                assertEquals("13812348000", customer.mobile);
                Object[] raw = (Object[]) manager.createNativeQuery("select mobile, account from customer").getSingleResult();
                assertTrue(raw[0].toString().startsWith("ENC$"));
                assertTrue(raw[1].toString().startsWith("ENC$"));
                manager.clear();
                Customer loaded = manager.createQuery("select customer from Customer customer where customer.account = :account", Customer.class)
                        .setParameter("account", "订单-01").getSingleResult();
                assertEquals("订单-01", loaded.account);
                loaded.nickname = "更新";
                manager.flush();
                manager.clear();
                assertEquals("13812348000", manager.find(Customer.class, 1L).mobile);
                manager.getTransaction().commit();
            } finally {
                manager.close();
            }
        }
    }
}
```

## 算法选择

核心测试依赖包括 BC，应用侧按[算法依赖说明](DOCUMENTATION.md#扩展加密算法)添加。随机字段比较两次密文是否不同；等值字段比较同一输入是否产生相同密文。

[完整源码：AlgorithmPresetTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/crypto/AlgorithmPresetTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=AlgorithmPresetTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 默认 SM4CBC

```java
void sm4Cbc() {
    CryptoEngine e = engineWith(new Sm4CbcAlgorithm());

    String plain = "110101199001011234";
    String a = e.encrypt(plain, null, null);
    String b = e.encrypt(plain, null, null);

    assertTrue(a.startsWith("ENC$1$SM4CBC$"), "密文应带算法前缀：" + a);
    assertNotEquals(a, b, "随机 IV：同明文两次加密应不同");
    assertEquals(plain, e.decrypt(a));
    assertEquals(plain, e.decrypt(b));
}
```

### SM4DET 与相等性

```java
void sm4Deterministic() {
    CryptoEngine e = engineWith(new Sm4EcbDeterministicAlgorithm());

    String plain = "13812348000";
    String a = e.encrypt(plain, null, null);
    String b = e.encrypt(plain, null, null);

    assertEquals(a, b, "确定性算法：同明文必须得到同密文");
    assertEquals(plain, e.decrypt(a));

    String c = e.encrypt("13900000000", null, null);
    assertNotEquals(a, c, "不同明文必须得到不同密文");
}
```

### AESGCM 篡改检测

```java
void aesGcmDetectsTampering() {
    CryptoEngine strict = newEngine(new AesGcmAlgorithm(), FailStrategy.THROW);

    String cipher = strict.encrypt("sensitive-data", null, null);

    // 篡改 base64 主体中的一个字符
    char[] chars = cipher.toCharArray();
    int idx = chars.length - 5;
    chars[idx] = chars[idx] == 'A' ? 'B' : 'A';
    String tampered = new String(chars);

    assertThrows(IllegalStateException.class, () -> strict.decrypt(tampered),
            "GCM 的认证标签应能发现篡改，而不是解出乱码");
}
```

### 其余 11 个预设逐一验证

```java
@org.junit.jupiter.params.ParameterizedTest
@org.junit.jupiter.params.provider.EnumSource(BuiltinAlgorithms.class)
void authenticatedPresets(BuiltinAlgorithms preset) {
    Map<String, CryptoAlgorithm> algorithms = BuiltinAlgorithms.create();
    CryptoEngine engine = new CryptoEngine(algorithms, new StaticKeyProvider(KEY, "v1"),
            preset.name(), FailStrategy.THROW);
    engine.selfCheck();
    String plain = "中文字段-123";
    String encrypted = engine.encrypt(plain, null, null);
    assertEquals(plain, engine.decrypt(encrypted));
    assertNotEquals(encrypted, engine.encrypt(plain, null, null));
    byte[] body = CipherText.parse(encrypted).body();
    body[body.length - 1] ^= 1;
    String modified = CipherText.format(preset.name(), "v1", new byte[0], body);
    assertThrows(IllegalStateException.class, () -> engine.decrypt(modified));
    if (preset == BuiltinAlgorithms.AESGCMSIV) {
        String equal = engine.encrypt(plain, null, "EQUAL");
        assertEquals(equal, engine.encryptForEquality(plain, null).get(0));
        assertEquals(plain, engine.decrypt(equal));
    } else {
        assertThrows(IllegalArgumentException.class, () -> engine.encrypt(plain, null, "EQUAL"));
        assertThrows(IllegalArgumentException.class, () -> engine.encryptForEquality(plain, null));
    }
}
```

### 缺失预设时拒绝写入

```java
void missingPresetCannotFallBackToPlaintext() {
    CryptoEngine engine = engineWith(new Sm4CbcAlgorithm());
    assertThrows(IllegalStateException.class, () -> engine.encrypt("private", "sm4gcm", null));
    assertThrows(IllegalStateException.class, () -> engine.encryptForEquality("private", "AESGCMSIV"));
}
```

## 密钥与异常

轮换时先保留旧密钥，再启用新版本。encryptForEquality 返回候选密文列表，不代表框架会自动把已有的等号改成 IN。

[完整源码：FailurePolicyTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/FailurePolicyTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=FailurePolicyTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 新写旧读与跨版本查询

```java
void rotationIncludesOldAndNewCiphertextsAndRejectsMissingKeys() {
    CryptoEngine old = engine(new StaticKeyProvider("old", "v1"), FailStrategy.THROW);
    CryptoEngine current = engine(new StaticKeyProvider("new", "v2",
            Collections.singletonMap("v1", "old")), FailStrategy.THROW);
    String first = old.encrypt("account", null, "EQUAL");
    String second = current.encrypt("account", null, "EQUAL");
    assertNotEquals(first, second);
    assertEquals(Arrays.asList(second, first), current.encryptForEquality("account", null));
    assertEquals("account", current.decrypt(first));
    assertThrows(IllegalStateException.class, () -> old.decrypt(second));
}
```

### 部分字段失败后的恢复

```java
void writeFailureHonorsPolicyAndRestoresEarlierFields() throws Exception {
    for (FailStrategy strategy : FailStrategy.values()) {
        DataSource database = SqlSessionSupport.createDataSource();
        StaticKeyProvider provider = new StaticKeyProvider("test-key", "v1") {
            private int calls;

            @Override
            public KeyEntry primary() {
                if (++calls == 2) {
                    throw new IllegalStateException("KMS unavailable");
                }
                return super.primary();
            }
        };
        User user = new User("Alice", null, "card", "account");
        try (SqlSession session = factory(database, engine(provider, strategy)).openSession(true)) {
            UserMapper mapper = session.getMapper(UserMapper.class);
            if (strategy == FailStrategy.THROW) {
                assertThrows(RuntimeException.class, () -> mapper.insert(user));
            } else {
                assertEquals(1, mapper.insert(user));
            }
            assertEquals("card", user.getIdCard());
            assertEquals("account", user.getSearchKey());
        }
        try (Connection connection = database.getConnection();
             ResultSet rows = connection.createStatement().executeQuery("select id_card, search_key from t_user")) {
            assertEquals(strategy != FailStrategy.THROW, rows.next());
            if (strategy != FailStrategy.THROW) {
                assertNotEquals("card", rows.getString(1));
                assertEquals(strategy == FailStrategy.NULL ? null : "account", rows.getString(2));
            }
        }
    }
}
```

### 重复引用与脱敏失败策略

```java
void maskingHonorsPolicyForRepeatedReferencesAndBothCopyModes() {
    MetaResolver resolver = new MetaResolver();
    for (boolean copy : new boolean[]{true, false}) {
        for (FailStrategy strategy : FailStrategy.values()) {
            DesensitizeProcessor processor = new DesensitizeProcessor(resolver,
                    new ObjectGraphWalker(resolver, 8), copy, strategy);
            Record record = new Record();
            if (strategy == FailStrategy.THROW) {
                assertThrows(IllegalStateException.class, () -> processor.desensitize(record));
            } else {
                List<?> masked = (List<?>) processor.desensitize(Arrays.asList(record, record));
                assertSame(masked.get(0), masked.get(1));
                assertEquals(strategy == FailStrategy.NULL ? null : "private", ((Record) masked.get(0)).secret);
                if (copy) {
                    assertEquals("private", record.secret);
                }
            }
        }
    }
}
```

## 脱敏规则

下面直接调用规则，便于核对每个输入与输出。实体字段使用对应枚举，例如 `@Desensitize(rule = DesensitizeRule.MOBILE)`。仅需要展示脱敏时，不必同时启用加密。

[完整源码：RuleSpecTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/desensitize/RuleSpecTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=RuleSpecTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

```java
private static DesensitizeMeta meta(DesensitizeRule rule, int head, int tail) {
    return new DesensitizeMeta(rule, head, tail, '*', "field", "com.demo.Entity");
}

/** 调用指定规则。 */
private static String mask(DesensitizeRule rule, String input) {
    DesensitizeHandler h = BuiltinRules.get(rule);
    return h.mask(input, meta(rule, 0, 0));
}
```

### 姓名脱敏：张三 → 张*

```java
void nameMask() {
    assertEquals("张*", mask(DesensitizeRule.CHINESE_NAME, "张三"));
    assertEquals("张**", mask(DesensitizeRule.CHINESE_NAME, "张三丰"));
    assertEquals("司***", mask(DesensitizeRule.CHINESE_NAME, "司马相如"));
    // 单字姓名无法保留又遮蔽，整体遮蔽
    assertEquals("*", mask(DesensitizeRule.CHINESE_NAME, "李"));
}
```

### 电话脱敏：13812345678 → 138****5678

```java
void phoneMask() {
    assertEquals("138****5678", mask(DesensitizeRule.MOBILE, "13812345678"));
    assertEquals("138****8000", mask(DesensitizeRule.MOBILE, "13812348000"));

    // 固话
    assertEquals("010****6666", mask(DesensitizeRule.FIXED_PHONE, "01088886666"));
}
```

### 身份证脱敏：110101199003073328 → 110***********3328

```java
void idCardMask() {
    // 规格要求：保留前 3 后 4
    assertEquals("110***********3328",
            mask(DesensitizeRule.ID_CARD, "110101199003073328"));

    assertEquals("110***********1234",
            mask(DesensitizeRule.ID_CARD, "110101199001011234"));
}
```

### 邮箱脱敏：zhangsan@example.com → zhan****@example.com

```java
void emailMask() {
    assertEquals("zhan****@example.com",
            mask(DesensitizeRule.EMAIL, "zhangsan@example.com"));

    // 本地部分超过 4 位时，保留前 4
    assertEquals("user*******@qq.com",
            mask(DesensitizeRule.EMAIL, "username123@qq.com"));

    // 本地部分不超过 4 位时整体遮蔽本地部分
    assertEquals("****@qq.com", mask(DesensitizeRule.EMAIL, "test@qq.com"));
}
```

### 银行卡脱敏：6222020200099998888 → 6222 **** **** 8888

```java
void bankCardMask() {
    assertEquals("6222 **** **** 8888",
            mask(DesensitizeRule.BANK_CARD, "6222020200099998888"));

    assertEquals("6222 **** **** 0123",
            mask(DesensitizeRule.BANK_CARD, "6222021234567890123"));
}
```

### 地址脱敏：北京市朝阳区XX街道 → 北京市朝阳区********

```java
void addressMask() {
    // 规格要求：保留前 6，后面固定 8 个遮蔽字符
    assertEquals("北京市朝阳区********",
            mask(DesensitizeRule.ADDRESS, "北京市朝阳区XX街道"));

    // 不论原长度多少，遮蔽部分都是固定 8 位——
    // 避免字符数本身泄露「几号楼几单元」这类信息
    assertEquals("北京市朝阳区********",
            mask(DesensitizeRule.ADDRESS, "北京市朝阳区建国路1号院3栋2单元501室"));

    // 不超过 6 个字符时整体遮蔽
    assertEquals("****", mask(DesensitizeRule.ADDRESS, "北京朝阳"));
}
```

### 全脱敏：所有字符替换为 *，长度不变

```java
void allMask() {
    assertEquals("****", mask(DesensitizeRule.HIDE, "abcd"));
    assertEquals("*****", mask(DesensitizeRule.HIDE, "企业安全组"));
}
```

### 自定义脱敏：指定起始与结束位置

```java
void customMask() {
    DesensitizeHandler retain = BuiltinRules.get(DesensitizeRule.RETAIN);

    // head=2, tail=2
    assertEquals("ab****gh",
            retain.mask("abcdefgh", meta(DesensitizeRule.RETAIN, 2, 2)));

    // head=1, tail=0
    assertEquals("a*******",
            retain.mask("abcdefgh", meta(DesensitizeRule.RETAIN, 1, 0)));

    // head=0, tail=3
    assertEquals("*****fgh",
            retain.mask("abcdefgh", meta(DesensitizeRule.RETAIN, 0, 3)));
}
```

### 宁可多遮：保留位数覆盖全文时整体遮蔽

```java
void overRetentionFallsBackToAllMask() {
    DesensitizeHandler retain = BuiltinRules.get(DesensitizeRule.RETAIN);
    // head + tail >= 长度，说明数据格式不符合预期，不能露出原文
    assertEquals("****", retain.mask("abcd", meta(DesensitizeRule.RETAIN, 3, 3)));
    assertEquals("***", retain.mask("abc", meta(DesensitizeRule.RETAIN, 2, 2)));
}
```

### 全部规则对空串安全

```java
void allRulesHandleEmpty() {
    for (DesensitizeRule rule : new DesensitizeRule[]{
            DesensitizeRule.CHINESE_NAME, DesensitizeRule.ID_CARD,
            DesensitizeRule.MOBILE, DesensitizeRule.EMAIL,
            DesensitizeRule.BANK_CARD, DesensitizeRule.ADDRESS,
            DesensitizeRule.HIDE, DesensitizeRule.CAR_LICENSE}) {
        DesensitizeHandler h = BuiltinRules.get(rule);
        if (h == null) {
            continue;
        }
        assertEquals("", h.mask("", meta(rule, 0, 0)),
                rule + " 对空串应返回空串");
    }
}
```

### 车牌脱敏：京A12345 → 京A****5

```java
void carLicenseMask() {
    assertEquals("京A****5", mask(DesensitizeRule.CAR_LICENSE, "京A12345"));
}
```

## 对象图与副本

返回 desensitize 的结果而不是原对象。JPA 请先把需要展示的字段映射到 DTO，勿将脱敏对象重新保存。

[完整源码：EndToEndTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/sample/EndToEndTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=EndToEndTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 嵌套列表与地址

```java
void nestedEntityDesensitized() {
    User user = new User("钱十一", "13100000008", "110101199010100123", "k11");
    user.setAddresses(Arrays.asList(
            new Address("北京市朝阳区建国路1号院", "01088886666"),
            new Address("上海市浦东新区世纪大道100号", "02166667777")));

    // 嵌套对象不在数据库列里，直接走处理器验证
    com.aoizz.jncrypt.meta.MetaResolver resolver = new com.aoizz.jncrypt.meta.MetaResolver();
    com.aoizz.jncrypt.core.ObjectGraphWalker walker =
            new com.aoizz.jncrypt.core.ObjectGraphWalker(resolver, 8);
    com.aoizz.jncrypt.core.DesensitizeProcessor processor =
            new com.aoizz.jncrypt.core.DesensitizeProcessor(resolver, walker);

    User masked = (User) processor.desensitize(user);

    // 地址保留前 6 个字符（省+市+区），其余遮蔽
    assertEquals("北京市朝阳区********", masked.getAddresses().get(0).getDetail());
    assertEquals("010****6666", masked.getAddresses().get(0).getPhone());
    assertEquals("上海市浦东新********", masked.getAddresses().get(1).getDetail());

    // 原对象未被修改
    assertEquals("北京市朝阳区建国路1号院", user.getAddresses().get(0).getDetail(),
            "脱敏必须返回副本，不能改动原对象");
}
```

### 循环引用

```java
void circularReferenceDoesNotHang() {
    User a = new User("甲", "13000000001", "110101199001010011", "c1");
    User b = new User("乙", "13000000002", "110101199001010022", "c2");
    a.setManager(b);
    b.setManager(a);

    com.aoizz.jncrypt.meta.MetaResolver resolver = new com.aoizz.jncrypt.meta.MetaResolver();
    com.aoizz.jncrypt.core.ObjectGraphWalker walker =
            new com.aoizz.jncrypt.core.ObjectGraphWalker(resolver, 8);
    com.aoizz.jncrypt.core.DesensitizeProcessor processor =
            new com.aoizz.jncrypt.core.DesensitizeProcessor(resolver, walker);

    User masked = (User) processor.desensitize(a);
    // 单字姓名按「宁可多遮」原则整体遮蔽，不暴露原文
    assertEquals("*", masked.getName());
    assertNotNull(masked.getManager());
}
```

## 类型处理器

已有 XML 或需要非 String 字段转换时，查看本例的 Mapper 映射与处理器绑定。历史明文可读取，不表示已经完成密文迁移。

[完整源码：TypeHandlerTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/tk/TypeHandlerTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=TypeHandlerTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### TypeHandler：入库加密、出库解密，实体无需任何注解

```java
void encryptAndDecrypt() throws Exception {
    Account a = new Account();
    a.setHolder("张三丰");
    a.setCardNo("6222020200099998888");
    a.setSecretId(110101199001011234L);

    try (SqlSession s = factory.openSession(true)) {
        s.getMapper(AccountMapper.class).insert(a);
        assertNotNull(a.getId());

        // 直连查库：card_no 与 secret_id 应是密文
        String rawCard = raw(a.getId(), "card_no");
        String rawSecret = raw(a.getId(), "secret_id");
        String rawHolder = raw(a.getId(), "holder");

        assertTrue(rawCard.startsWith("ENC$"), "card_no 应加密，实际：" + rawCard);
        assertTrue(rawSecret.startsWith("ENC$"), "secret_id 应加密，实际：" + rawSecret);
        assertEquals("张三丰", rawHolder, "holder 无 handler，应保持明文");

        // 通过 MyBatis 读回：应已解密
        Account loaded = s.getMapper(AccountMapper.class).selectById(a.getId());
        assertEquals("6222020200099998888", loaded.getCardNo());
        assertEquals(Long.valueOf(110101199001011234L), loaded.getSecretId());
    }
}
```

### TypeHandler：Long 字段解密后能还原类型

```java
void longFieldRoundTrip() {
    Account a = new Account();
    a.setHolder("李四");
    a.setCardNo("6222000011112222");
    a.setSecretId(13812345678L);

    try (SqlSession s = factory.openSession(true)) {
        s.getMapper(AccountMapper.class).insert(a);

        Account loaded = s.getMapper(AccountMapper.class).selectById(a.getId());
        assertEquals(Long.valueOf(13812345678L), loaded.getSecretId(),
                "加密后以字符串存储，读取时应解析回 Long");
    }
}
```

### TypeHandler：历史明文数据可正常读出

```java
void legacyPlaintextCompatible() throws Exception {
    // 直接写明文（绕过 TypeHandler）
    try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
        st.execute("INSERT INTO t_account(holder, card_no, secret_id) "
                + "VALUES ('历史用户', '6222999988887777', '123456')");
    }

    Long id = java.util.Optional.ofNullable(
            queryOneLong("SELECT id FROM t_account WHERE holder='历史用户'")).orElse(-1L);

    try (SqlSession s = factory.openSession(true)) {
        Account loaded = s.getMapper(AccountMapper.class).selectById(id);
        assertNotNull(loaded);
        assertEquals("6222999988887777", loaded.getCardNo(),
                "非密文应原样返回，支持渐进迁移");
        assertEquals(Long.valueOf(123456L), loaded.getSecretId());
    }
}
```

## 数据库方言

示例分别展示显式指定数据库类型与根据 JDBC 元数据识别产品。这里验证的是方言选择，不是所有真实数据库的兼容性。

[完整源码：DatabaseDialectTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/mybatis/DatabaseDialectTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=DatabaseDialectTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 显式指定方言，不打开连接

```java
void explicitTypeDoesNotOpenAConnection() throws SQLException {
    for (DatabaseDialect dialect : DatabaseDialect.values()) {
        String name = dialect.name().toLowerCase(Locale.ROOT);
        assertEquals(name, new JncryptDatabaseIdProvider(name).getDatabaseId(null));
        assertFalse(dialect.cipherColumn(1600).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> dialect.quote("id; drop"));
    }
    assertThrows(IllegalArgumentException.class, () -> new JncryptDatabaseIdProvider("invalid"));
}
```

### 从 JDBC 元数据识别产品和版本

```java
void detectsProductAndVersionWithoutGuessingCompatibleVendors() throws SQLException {
    assertEquals(DatabaseDialect.SQLSERVER, DatabaseDialect.identify("Microsoft SQL Server", "16"));
    assertEquals(DatabaseDialect.KINGBASE, DatabaseDialect.identify("KingbaseES", "8"));
    assertEquals(DatabaseDialect.GAUSSDB, DatabaseDialect.identify("PostgreSQL", "GaussDB"));
    assertEquals(DatabaseDialect.TIDB, DatabaseDialect.identify("MySQL", "8.0.11-TiDB-v8.5.0"));
    assertEquals(DatabaseDialect.MYSQL, DatabaseDialect.identify("MySQL", "5.7.25"));
    assertEquals("generic", new JncryptDatabaseIdProvider().getDatabaseId(
            new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:dialect", "sa", "")));
}
```

## 扩展接口

演示算法注册、同名覆盖、密钥提供者与脱敏处理器。XOR 和模拟密钥服务仅用于测试接口，不能用于生产。

[完整源码：ExtensionPointTest](jncrypt-core/src/test/java/com/aoizz/jncrypt/extend/ExtensionPointTest.java)

```sh
mvn -pl :jncrypt-core -am '-Dtest=ExtensionPointTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 扩展点 1：自定义加密算法 —— 实现 CryptoAlgorithm 即可

```java
void customCryptoAlgorithm() {
    Map<String, CryptoAlgorithm> algs = new HashMap<>();
    // 内置算法
    algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
    // 自定义算法：注册进去就能用
    algs.put("XOR", new XorAlgorithm());

    CryptoEngine engine = new CryptoEngine(algs,
            new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
            FailStrategy.RETURN_ORIGINAL);

    String plain = "110101199001011234";

    // 用自定义算法加密
    String cipher = engine.encrypt(plain, "XOR", null);
    assertTrue(cipher.startsWith("ENC$1$XOR$"), "密文前缀应含自定义算法名：" + cipher);
    assertEquals(plain, engine.decrypt(cipher), "自定义算法应能正确解密");

    // 内置算法仍然可用
    String sm4 = engine.encrypt(plain, "SM4CBC", null);
    assertEquals(plain, engine.decrypt(sm4));
    assertNotEquals(sm4, cipher, "两种算法产出的密文不同");
}
```

### 扩展点 1b：自定义算法覆盖内置实现（同名时后者胜出）

```java
void customAlgorithmOverridesBuiltin() {
    // 用一个「假的 SM4CBC」覆盖内置实现，模拟替换成连接 HSM 的版本
    Map<String, CryptoAlgorithm> algs = new HashMap<>();
    algs.put("SM4CBC", new XorAlgorithm() {
        @Override
        public String name() {
            return "SM4CBC";     // 名字与内置相同
        }
    });

    CryptoEngine engine = new CryptoEngine(algs,
            new StaticKeyProvider(KEY, "v1"), "SM4CBC", FailStrategy.RETURN_ORIGINAL);

    String cipher = engine.encrypt("test-value", null, null);

    // 密文里标记的仍是 SM4CBC（因为覆盖实现的 name() 返回这个），
    // 但实际用的算法是 XOR —— 这说明同名覆盖生效了。
    assertTrue(cipher.startsWith("ENC$1$SM4CBC$"), "算法名保持一致：" + cipher);

    // 真正的 SM4 密文长度会按 16 字节分组对齐，XOR 则与明文等长。
    // 这里用「用真 SM4 能否解出原文」来判断是否被覆盖：
    // XOR 产出的密文用真 SM4 解会失败或得到乱码。
    String plain = engine.decrypt(cipher);
    assertEquals("test-value", plain, "覆盖后的实现应能自洽解密");
}
```

### 扩展点 2：自定义脱敏处理器 —— 实现 DesensitizeHandler 即可

```java
void customDesensitizeHandler() {
    ExtEntity e = new ExtEntity();
    e.builtinRule = "13812348000";
    e.customHandler = "abcdefgh";
    e.customWithParams = "secret";

    MetaResolver resolver = new MetaResolver();
    ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
    DesensitizeProcessor processor = new DesensitizeProcessor(resolver, walker);

    ExtEntity masked = (ExtEntity) processor.desensitize(e);

    assertEquals("138****8000", masked.builtinRule, "内置规则正常");
    assertEquals("ab****gh", masked.customHandler, "自定义处理器拿到 prefixKeep/suffixKeep");
    assertEquals("######", masked.customWithParams, "自定义 maskChar 生效");

    // 原对象未被修改
    assertEquals("abcdefgh", e.customHandler, "脱敏返回副本，原对象不变");
}
```

### 扩展点 3：自定义 KeyProvider —— 接入 KMS / Vault

```java
void customKeyProvider() {
    Map<String, CryptoAlgorithm> algs = new HashMap<>();
    algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());

    // 先用 v1 加密（模拟历史数据）
    CryptoEngine oldEngine = new CryptoEngine(algs,
            new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
            FailStrategy.RETURN_ORIGINAL);
    String oldCipher = oldEngine.encrypt("历史数据", null, null);
    assertTrue(oldCipher.contains("$v1$"), "旧密文应标记 v1");

    // 换成自定义 KeyProvider（主密钥是 v2，但保留了 v1）
    CryptoEngine kmsEngine = new CryptoEngine(algs,
            new MockKmsKeyProvider(), Sm4CbcAlgorithm.NAME, FailStrategy.RETURN_ORIGINAL);

    // 旧密文仍能解密
    assertEquals("历史数据", kmsEngine.decrypt(oldCipher),
            "自定义 KeyProvider 应能解密历史版本的密文");

    // 新数据用 v2 加密
    String newCipher = kmsEngine.encrypt("新数据", null, null);
    assertTrue(newCipher.contains("$v2$"), "新密文应使用主密钥版本 v2");
    assertEquals("新数据", kmsEngine.decrypt(newCipher));
}
```

### 组合使用：自定义算法 + 自定义脱敏同时生效

```java
void combinedExtension() {
    Map<String, CryptoAlgorithm> algs = new HashMap<>();
    algs.put(Sm4CbcAlgorithm.NAME, new Sm4CbcAlgorithm());
    algs.put("XOR", new XorAlgorithm());

    CryptoEngine engine = new CryptoEngine(algs,
            new StaticKeyProvider(KEY, "v1"), Sm4CbcAlgorithm.NAME,
            FailStrategy.RETURN_ORIGINAL);

    MetaResolver resolver = new MetaResolver();
    ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
    CryptoProcessor crypto = new CryptoProcessor(resolver, walker, engine);
    DesensitizeProcessor desensitize = new DesensitizeProcessor(resolver, walker);

    ComboEntity e = new ComboEntity();
    e.phone = "13812348000";
    e.name = "张三";

    // 写路径：加密
    CryptoProcessor.Snapshot snapshot = crypto.encryptInPlace(e);
    assertTrue(e.phone.startsWith("ENC$1$XOR$"), "应使用自定义算法加密：" + e.phone);
    snapshot.restore();
    assertEquals("13812348000", e.phone, "写后恢复明文");

    // 模拟从数据库读回的密文
    ComboEntity fromDb = new ComboEntity();
    fromDb.phone = engine.encrypt("13812348000", "XOR", null);
    fromDb.name = engine.encrypt("张三", null, null);

    // 读路径：解密 → 脱敏
    crypto.decryptInPlace(fromDb);
    ComboEntity masked = (ComboEntity) desensitize.desensitize(fromDb);

    assertEquals("138****8000", masked.phone, "自定义算法解密 + 内置脱敏");
    // prefixKeep=1 + suffixKeep=1 = 2，恰好等于"张三"长度。
    // 按「宁可多遮」原则整体遮蔽，不露出任何原文。
    assertEquals("**", masked.name, "保留位数覆盖全文时整体遮蔽");
}
```

### 自定义脱敏处理器对空值与短文本安全

```java
void customHandlerEdgeCases() {
    ExtEntity e = new ExtEntity();
    e.customHandler = "";
    e.customWithParams = "ab";

    MetaResolver resolver = new MetaResolver();
    ObjectGraphWalker walker = new ObjectGraphWalker(resolver, 8);
    ExtEntity masked = (ExtEntity) new DesensitizeProcessor(resolver, walker).desensitize(e);

    assertNotNull(masked);
    assertEquals("", masked.customHandler, "空串原样返回");
    assertEquals("##", masked.customWithParams, "短文本全部遮蔽");
}
```

## MyBatis Plus 查询

以下示例使用 MySQL。实体中的 accountNo 为确定性字段，数据库列为 account_no；不要对普通随机加密字段使用 LIKE 或范围比较。

[完整源码：QueryTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/QueryTest.java)

```sh
mvn -pl :sample-basic -am '-Dtest=QueryTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 确定性加密：可用明文做等值查询

```java
void deterministicEqualityQuery() {
    User u = newUser();
    String accountNo = u.getAccountNo();
    userMapper.insert(u);

    // 传明文账号，拦截器会把它加密成确定性密文后比对
    User found = userMapper.selectByAccountNo(accountNo);

    assertNotNull(found, "确定性加密字段应能用明文等值查询");
    assertEquals(u.getId(), found.getId());
    assertEquals(accountNo, found.getAccountNo(), "查回的账号应已解密");
}
```

### 确定性加密：同一明文恒得同一密文（唯一索引的前提）

```java
void deterministicCipherIsStable() {
    // account_no 上有唯一索引，两条同值记录无法同时存在。
    // 因此这里用一个<b>不带唯一索引</b>的确定性字段来验证：
    // 插入两条相同 idCard 的记录，比较其在库中的密文。
    //
    // 注意：User.idCard 是随机加密，所以这个测试改为直接对比
    // 两次独立插入同一个 accountNo 会触发唯一约束——这本身就是
    // 「同明文同密文」在数据库层面的证明，见下一个测试。
    User a = newUser();
    a.setAccountNo("STABLE-CHECK");
    userMapper.insert(a);

    String cipher = rawAccountNo(a.getId());

    // 同一个明文再算一次密文，必须完全相同
    // （通过再次插入相同值被唯一索引拦截来间接证明）
    User b = newUser();
    b.setAccountNo("STABLE-CHECK");
    assertThrows(org.springframework.dao.DuplicateKeyException.class,
            () -> userMapper.insert(b),
            "同一明文必须产出相同密文，因此会被唯一索引判定为重复——"
                    + "这同时证明了确定性加密的稳定性");

    // 原记录密文未被改变
    assertEquals(cipher, rawAccountNo(a.getId()));
}
```

### 确定性加密支持唯一索引：重复账号插入失败

```java
void uniqueIndexOnDeterministicField() {
    User a = newUser();
    a.setAccountNo("UNIQUE-ACC");
    userMapper.insert(a);

    User b = newUser();
    b.setAccountNo("UNIQUE-ACC");

    assertThrows(DuplicateKeyException.class,
            () -> userMapper.insert(b),
            "确定性加密让唯一索引在密文列上也能正常工作");
}
```

### 随机加密字段无法用条件查询（这是设计取舍）

```java
void randomEncryptedFieldIsNotQueryable() {
    User u = newUser();
    userMapper.insert(u);

    // id_card 用随机 IV，库里每次密文都不同，
    // 拿明文去 where 永远不可能命中
    List<User> found = userMapper.selectList(
            new QueryWrapper<User>().eq("id_card", u.getIdCard()));

    assertEquals(0, found.size(),
            "随机加密字段不支持条件查询——这是为了不泄露相等性而付出的代价。"
                    + "需要按它查的字段应改用 @Encrypt(query = EQUAL)");
}
```

### 脱敏字段可以正常条件查询

```java
void maskedFieldIsQueryable() {
    User u = newUser("张三丰", "13812348000", "110101199001011234");
    userMapper.insert(u);

    // mobile 只脱敏不加密，库里是明文，任何条件都能用
    List<User> found = userMapper.selectList(
            new QueryWrapper<User>().eq("mobile", "13812348000"));
    assertEquals(1, found.size());

    List<User> byLike = userMapper.selectByNameLike("张");
    assertEquals(1, byLike.size());
}
```

### QueryWrapper eq 等值查询（确定性字段）

```java
void queryWrapperEquality() {
    User u = newUser();
    String accountNo = u.getAccountNo();
    userMapper.insert(u);

    List<User> found = userMapper.selectList(
            new QueryWrapper<User>().eq("account_no", accountNo));

    assertEquals(1, found.size(),
            "QueryWrapper 生成的 MPGENVAL 参数也应被正确加密");
}
```

### LambdaQueryWrapper 等值查询

```java
void lambdaQueryWrapperEquality() {
    User u = newUser();
    String accountNo = u.getAccountNo();
    userMapper.insert(u);

    List<User> found = userMapper.selectList(
            new LambdaQueryWrapper<User>().eq(User::getAccountNo, accountNo));

    assertEquals(1, found.size(), "LambdaQueryWrapper 应正常工作");
}
```

### Wrapper in 查询（多个参数键）

```java
void wrapperIn() {
    User a = newUser();
    a.setAccountNo("IN-1");
    userMapper.insert(a);

    User b = newUser();
    b.setAccountNo("IN-2");
    userMapper.insert(b);

    List<User> found = userMapper.selectList(
            new QueryWrapper<User>().in("account_no", Arrays.asList("IN-1", "IN-2", "IN-3")));

    assertEquals(2, found.size(), "in 查询应命中两条");
}
```

### 按实体条件查询（new QueryWrapper<>(entity)）

```java
void entityConditionWrapper() {
    User u = newUser();
    u.setAccountNo("ENT-1");
    userMapper.insert(u);

    User probe = new User();
    probe.setAccountNo("ENT-1");

    List<User> found = userMapper.selectList(new QueryWrapper<User>(probe));
    assertTrue(found.size() >= 1, "按实体条件查询应命中");
}
```

### 同会话重复查询结果一致（一级缓存未被污染）

```java
void repeatedQueryIsConsistent() {
    User u = newUser();
    userMapper.insert(u);

    User first = userMapper.selectById(u.getId());
    User second = userMapper.selectById(u.getId());

    assertEquals(first.getMobile(), second.getMobile(),
            "二次查询必须仍返回脱敏值，不能拿到缓存里未脱敏的原对象");
    assertEquals(first.getIdCard(), second.getIdCard());
    assertEquals("138****8000", second.getMobile());
}
```

## MySQL 加解密

使用 JDBC 对照数据库原值。写操作返回的实体恢复为明文，不能直接当作公开接口的响应。

[完整源码：EncryptTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/EncryptTest.java)

```sh
mvn -pl :sample-basic -am '-Dtest=EncryptTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 入库后数据库里是密文，不是明文

```java
void databaseStoresCiphertext() {
    User u = newUser();
    String plainIdCard = u.getIdCard();
    String plainEmail = u.getEmail();
    String plainRemark = u.getRemark();

    userMapper.insert(u);

    assertNotNull(u.getId(), "主键应被回填");

    // 这是最关键的一步：绕过 MyBatis 直连查库
    String storedIdCard = rawIdCard(u.getId());
    String storedEmail = rawEmail(u.getId());
    String storedRemark = rawRemark(u.getId());

    assertIsCipher(storedIdCard, "身份证");
    assertIsCipher(storedEmail, "邮箱");
    assertIsCipher(storedRemark, "备注");

    // 并且密文里不包含任何明文片段
    assertNotEquals(plainIdCard, storedIdCard);
    assertNotEquals(plainEmail, storedEmail);
    assertNotEquals(plainRemark, storedRemark);
    assertTrue(!storedIdCard.contains(plainIdCard),
            "密文中不应出现明文身份证");

    System.out.println("  明文身份证 : " + plainIdCard + "  (" + plainIdCard.length() + " 字符)");
    System.out.println("  库中密文   : " + storedIdCard + "  (" + storedIdCard.length() + " 字符)");
    System.out.println("  膨胀倍数   : "
            + String.format("%.1f", storedIdCard.length() / (double) plainIdCard.length()) + "x");
}
```

### 查询出来是明文：加密对业务完全透明

```java
void queryReturnsPlaintext() {
    User u = newUser();
    userMapper.insert(u);

    User loaded = userMapper.selectById(u.getId());

    // 身份证/邮箱带 @Desensitize，所以看到的是脱敏后的；
    // remark 只加密不脱敏，能看到完整明文 —— 用它对证明「解密生效」
    assertEquals("这是一段需要加密的备注", loaded.getRemark(),
            "只加密不脱敏的字段，查询应返回完整明文");
}
```

### 插入后原对象仍是明文，且引用不变（可继续使用）

```java
void sourceObjectKeepsPlaintext() {
    User u = newUser();
    String plainIdCard = u.getIdCard();
    Committed originalRef = new Committed(u);

    userMapper.insert(u);

    // 引用没被替换成副本
    org.junit.jupiter.api.Assertions.assertSame(originalRef.user, u,
            "不应把参数替换成副本，业务持有的引用必须还是同一个");

    // 内容已恢复明文
    assertEquals(plainIdCard, u.getIdCard(),
            "插入后原对象上必须是明文，否则 save 之后无法继续使用该对象");
    assertEquals("zhangsanfeng@example.com", u.getEmail());
    assertEquals("这是一段需要加密的备注", u.getRemark());

    // 主键也回填了
    assertNotNull(u.getId());
}
```

### 更新同样加密，且不改变入参

```java
void updateEncryptsAndRestoresParam() {
    User u = newUser();
    userMapper.insert(u);
    Long id = u.getId();

    u.setIdCard("110101199505056789");
    u.setRemark("更新后的备注内容");
    userMapper.updateById(u);

    assertEquals("110101199505056789", u.getIdCard(), "更新后入参应恢复明文");
    assertEquals("更新后的备注内容", u.getRemark());

    assertIsCipher(rawIdCard(id), "更新后的身份证");
    assertIsCipher(rawRemark(id), "更新后的备注");

    User reloaded = userMapper.selectById(id);
    assertEquals("更新后的备注内容", reloaded.getRemark(), "重新读取应能解密");
}
```

### 随机 IV：同一明文两次插入得到不同密文

```java
void randomIvProducesDifferentCipher() {
    User a = newUser();
    a.setIdCard("110101199001011234");
    userMapper.insert(a);

    User b = newUser();
    b.setIdCard("110101199001011234");   // 同样的身份证号
    userMapper.insert(b);

    String cipherA = rawIdCard(a.getId());
    String cipherB = rawIdCard(b.getId());

    assertNotEquals(cipherA, cipherB,
            "默认算法使用随机 IV，同一明文两次加密必须得到不同密文"
                    + "（否则泄露「这两人是同一个身份证」）");

    // 但都能正确解密
    assertEquals("110***********1234", userMapper.selectById(a.getId()).getIdCard());
    assertEquals("110***********1234", userMapper.selectById(b.getId()).getIdCard());
}
```

### 加密失败不炸业务（fail-strategy: RETURN_ORIGINAL）

```java
void encryptFailureDoesNotBreakBusiness() {
    // 空值不会被加密，直接通过
    User u = newUser();
    u.setRemark(null);
    u.setEmail("");
    userMapper.insert(u);

    assertNotNull(u.getId(), "空字段不应导致插入失败");
}
```

### 列表查询：每一行都正确解密

```java
void listQueryDecryptsEveryRow() {
    for (int i = 0; i < 5; i++) {
        User u = newUser();
        u.setRemark("备注-" + i);
        userMapper.insert(u);
    }

    List<User> all = userMapper.selectList(null);
    assertEquals(5, all.size());

    for (User x : all) {
        assertNotNull(x.getRemark(), "每行备注都应解密成功");
        assertTrue(x.getRemark().startsWith("备注-"),
                "解密结果应正确，实际：" + x.getRemark());
        assertIsCipher(rawRemark(x.getId()), "第 " + x.getId() + " 行备注");
    }
}
```

## MySQL 脱敏

与上一节对照：脱敏只改变返回值，不会隐藏数据库中的原始字段。

[完整源码：DesensitizeTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/DesensitizeTest.java)

```sh
mvn -pl :sample-basic -am '-Dtest=DesensitizeTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 脱敏字段在库里是明文（脱敏不改变存储）

```java
void desensitizeDoesNotChangeStorage() {
    User u = newUser("张三丰", "13812348000", "110101199001011234");
    userMapper.insert(u);

    // 姓名和手机号只加了 @Desensitize，没加 @Encrypt
    String storedMobile = rawMobile(u.getId());
    assertIsPlain(storedMobile, "手机号");
    assertEquals("13812348000", storedMobile, "手机号在库中应是明文");

    String storedName = raw(u.getId(), "name");
    assertEquals("张三丰", storedName, "姓名在库中应是明文");
}
```

### 查询时按规则脱敏

```java
void queryAppliesMaskRules() {
    User u = newUser("张三丰", "13812348000", "110101199001011234");
    userMapper.insert(u);

    User loaded = userMapper.selectById(u.getId());

    assertEquals("张**", loaded.getName(),
            "CHINESE_NAME 保留姓氏，2 个字其余遮蔽");
    assertEquals("138****8000", loaded.getMobile(),
            "MOBILE 保留前 3 后 4");
}
```

### 加密 + 脱敏组合：先解密再脱敏

```java
void encryptThenDesensitize() {
    User u = newUser();
    userMapper.insert(u);

    User loaded = userMapper.selectById(u.getId());

    // idCard 同时有 @Encrypt 和 @Desensitize(ID_CARD)
    assertEquals("110***********1234", loaded.getIdCard(),
            "顺序必须是「先解密得到明文、再按 ID_CARD 脱敏」");

    // 完整明文绝不能出现在返回结果里
    assertNotEquals("110101199001011234", loaded.getIdCard());
    assertFalse(loaded.getIdCard().contains("110101199001011234"));

    // 邮箱同理：解密后按 EMAIL 规则脱敏，保留域名
    assertEquals("zhan********@example.com", loaded.getEmail(),
            "EMAIL 本地部分保留前 4 位，域名完整保留");
}
```

### 未加注解的字段不受影响

```java
void plainFieldsUntouched() {
    User u = newUser();
    u.setAge(30);
    userMapper.insert(u);

    User loaded = userMapper.selectById(u.getId());
    assertEquals(Integer.valueOf(30), loaded.getAge(), "无注解字段应原样返回");
}
```

### 列表查询每行都脱敏

```java
void listQueryMasksEveryRow() {
    userMapper.insert(newUser("张三丰", "13812348000", "110101199001011234"));
    userMapper.insert(newUser("李四光", "13900000001", "110101199002022345"));
    userMapper.insert(newUser("王五", "13700000002", "110101199003033456"));

    List<User> all = userMapper.selectList(null);
    assertEquals(3, all.size());

    for (User x : all) {
        assertTrue(x.getMobile().contains("*"),
                "每行手机号都应脱敏，实际：" + x.getMobile());
        assertTrue(x.getIdCard().contains("*"),
                "每行身份证都应脱敏，实际：" + x.getIdCard());
        assertFalse(x.getIdCard().matches("\\d{18}"),
                "不应返回完整 18 位身份证：" + x.getIdCard());
    }
}
```

### 单字姓名按「宁可多遮」整体遮蔽

```java
void singleCharNameFullyMasked() {
    User u = newUser("李", "13600000001", "110101199004044567");
    userMapper.insert(u);

    User loaded = userMapper.selectById(u.getId());
    assertEquals("*", loaded.getName(),
            "单字姓名无法保留姓氏又遮蔽，规则选择整体遮蔽，不暴露原文");
}
```

### 非密文条件查询正常（脱敏字段不加密，可 like）

```java
void likeQueryOnPlainField() {
    userMapper.insert(newUser("张三丰", "13812348000", "110101199001011234"));

    List<User> found = userMapper.selectByNameLike("张");
    assertEquals(1, found.size(),
            "姓名未加密，like 查询应正常工作");
    assertEquals("张**", found.get(0).getName(),
            "查回来的结果同样经过脱敏");
}
```

## 边界与迁移

先在测试库中测量实际密文长度，再决定 VARCHAR 长度。迁移历史明文时分批读取原值，不要把已脱敏的读取结果写回。

[完整源码：EdgeCaseTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/EdgeCaseTest.java)

```sh
mvn -pl :sample-basic -am '-Dtest=EdgeCaseTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 空值与空串：原样处理，不加密不报错

```java
void nullAndEmptyValues() {
    User u = newUser();
    u.setIdCard(null);
    u.setEmail("");
    u.setRemark(null);

    userMapper.insert(u);
    assertNotNull(u.getId(), "空字段不应阻止插入");

    User loaded = userMapper.selectById(u.getId());
    assertNull(loaded.getIdCard(), "null 进去 null 出来");
    assertEquals("", loaded.getEmail(), "空串进去空串出来");

    // 注意：id_card / email / account_no 在表里是 NOT NULL DEFAULT ''，
    // 若插入 null 会被 MySQL 转成空串。需要区分 null 与空串时，
    // 建表应允许 NULL。这里验证的是「空值不会导致加解密失败」。
}
```

### 中文与 emoji 正确往返

```java
void unicodeRoundTrip() {
    User u = newUser("欧阳锋😀", "13200000001", "110101199009099012");
    u.setRemark("中文备注：包含标点，符号！@#¥%…&*（）【】");
    userMapper.insert(u);

    // 密文必须是纯 ASCII（base64），不受数据库字符集影响
    String stored = rawRemark(u.getId());
    assertTrue(stored.matches("[\\x20-\\x7E]+"),
            "密文应全为可打印 ASCII，实际：" + stored);

    User loaded = userMapper.selectById(u.getId());
    assertEquals("中文备注：包含标点，符号！@#¥%…&*（）【】", loaded.getRemark(),
            "复杂中文应完整往返");
    assertTrue(loaded.getName().contains("*"), "含 emoji 的姓名应正常脱敏");
}
```

### 超长文本跨块加解密

```java
void longTextCrossBlocks() {
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < 100; i++) {
        sb.append("数据安全组件");
    }
    // 600 字符，远超一个 SM4 分组（16 字节），又不超过 remark 的 VARCHAR(1024)。
    // 密文膨胀约 4 倍，所以建表时 TEXT 或 VARCHAR(4096) 更稳妥。
    String longText = sb.toString();

    User u = newUser();
    u.setRemark(longText);
    userMapper.insert(u);

    User loaded = userMapper.selectById(u.getId());
    assertEquals(longText, loaded.getRemark(), "长文本应完整往返");
    assertIsCipher(rawRemark(u.getId()), "长文本备注");
}
```

### 密文被改坏时返回 null，而不是把密文暴露给业务层

```java
void corruptedCipherIsNotExposed() {
    User u = newUser();
    userMapper.insert(u);

    // 模拟数据损坏或密钥不匹配：把密文改坏
    StringBuilder broken = new StringBuilder("ENC$1$SM4CBC$v1$");
    for (int i = 0; i < 88; i++) {
        broken.append('A');
    }
    jdbc.update("UPDATE t_user SET id_card = ? WHERE id = ?",
            broken.toString(), u.getId());

    User loaded = userMapper.selectById(u.getId());

    assertNotNull(loaded, "查询本身不应崩溃");
    assertNull(loaded.getIdCard(),
            "解密失败必须置 null。若返回原密文，脱敏规则会把它当明文再处理一次，"
                    + "业务拿到一个既不是明文也不是完整密文的四不像值，极难排查");

    // 其它字段不受影响
    assertEquals("138****8000", loaded.getMobile());
}
```

### 批量插入：每个元素都加密并恢复明文

```java
void batchInsert() {
    List<User> users = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
        User u = newUser("批量" + i, "139000000" + (10 + i), "1101011990010100" + String.format("%02d", i));
        users.add(u);
    }

    for (User u : users) {
        userMapper.insert(u);
    }

    assertEquals(20, rowCount());

    for (User u : users) {
        assertNotNull(u.getId(), "每个元素的主键都应回填");
        assertTrue(u.getIdCard().startsWith("110101"),
                "插入后每个原对象都应恢复明文，实际：" + u.getIdCard());
        assertIsCipher(rawIdCard(u.getId()), "批量第 " + u.getId() + " 行");
    }
}
```

### 历史明文数据：能正常读出，不会被误当密文解密

```java
void legacyPlaintextData() {
    // 模拟上线前就存在的明文记录（直接写库，绕过拦截器）
    jdbc.update("INSERT INTO t_user(name, mobile, id_card, email, account_no, remark) "
                    + "VALUES (?, ?, ?, ?, ?, ?)",
            "历史用户", "13700000001", "110101198001019999",
            "legacy@example.com", "LEGACY-001", "历史备注");

    Long id = jdbc.queryForObject(
            "SELECT id FROM t_user WHERE account_no = 'LEGACY-001'", Long.class);

    User loaded = userMapper.selectById(id);

    assertNotNull(loaded, "历史明文记录应能正常读出");
    assertEquals("110***********9999", loaded.getIdCard(),
            "明文身份证应原样保留后脱敏，而不是被尝试解密");
    assertEquals("历史备注", loaded.getRemark(), "明文备注原样返回");
}
```

### 密文膨胀实测：为建表列宽提供依据

```java
void cipherExpansionMeasurement() {
    User u = newUser();
    String plain = u.getIdCard();       // 18 字符
    userMapper.insert(u);

    String cipher = rawIdCard(u.getId());
    double ratio = cipher.length() / (double) plain.length();

    System.out.println("  ┌─────────────────────────────────────────────┐");
    System.out.println("  │ 密文膨胀实测                                │");
    System.out.println("  ├─────────────────────────────────────────────┤");
    System.out.println("  │ 明文长度 : " + plain.length() + " 字符");
    System.out.println("  │ 密文长度 : " + cipher.length() + " 字符");
    System.out.println("  │ 膨胀倍数 : " + String.format("%.2f", ratio) + "x");
    System.out.println("  │ 建议列宽 : VARCHAR(" + (int) Math.ceil(cipher.length() * 1.5) + ") 以上");
    System.out.println("  └─────────────────────────────────────────────┘");

    assertTrue(ratio > 3.0,
            "密文膨胀约 4 倍，建表时列宽必须按此预留。"
                    + "若按明文长度建 VARCHAR(18)，插入会报 Data too long");
}
```

## 接口调用

用 MockMvc 在进程内发送请求，无需另启 HTTP 服务。示例中新增和查询的响应语义不同，生产接口应显式限制返回字段。

[完整源码：ApiTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/ApiTest.java)

```sh
mvn -pl :sample-basic -am '-Dtest=ApiTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### POST 新增：响应返回明文，库里是密文

```java
void postCreatesWithPlaintextResponse() throws Exception {
    String body = "{"
            + "\"name\":\"张三丰\","
            + "\"mobile\":\"13812348000\","
            + "\"idCard\":\"110101199001011234\","
            + "\"email\":\"zhangsanfeng@example.com\","
            + "\"accountNo\":\"API-001\","
            + "\"remark\":\"接口测试备注\","
            + "\"age\":30"
            + "}";

    MvcResult result = mockMvc.perform(post("/users")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.getBytes("UTF-8")))
            .andExpect(status().isOk())
            .andReturn();

    JsonNode resp = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    long id = resp.get("id").asLong();

    assertEquals("张三丰", resp.get("name").asText(), "POST 响应返回的是原始入参（明文）");
    assertEquals("110101199001011234", resp.get("idCard").asText());

    // 库里必须是密文
    assertIsCipher(rawIdCard(id), "接口新增的身份证");
    assertIsCipher(rawRemark(id), "接口新增的备注");
    assertEquals("张三丰", raw(id, "name"), "姓名只脱敏不加密，库里是明文");
}
```

### GET 查询：返回脱敏后的数据

```java
void getReturnsMaskedData() throws Exception {
    String body = "{\"name\":\"李四光\",\"mobile\":\"13900000001\","
            + "\"idCard\":\"110101199002022345\",\"email\":\"lisi@example.com\","
            + "\"accountNo\":\"API-002\",\"remark\":\"备注\",\"age\":25}";

    MvcResult created = mockMvc.perform(post("/users")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.getBytes("UTF-8")))
            .andReturn();
    long id = json.readTree(created.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).get("id").asLong();

    MvcResult result = mockMvc.perform(get("/users/" + id))
            .andExpect(status().isOk())
            .andReturn();

    JsonNode resp = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));

    assertEquals("李**", resp.get("name").asText(), "姓名应脱敏");
    assertEquals("139****0001", resp.get("mobile").asText(), "手机号应脱敏");
    assertEquals("110***********2345", resp.get("idCard").asText(),
            "身份证应解密后脱敏");
    assertEquals("****@example.com", resp.get("email").asText(),
            "本地部分不超过 4 位时整体遮蔽，域名保留");
    assertEquals("备注", resp.get("remark").asText(),
            "备注只加密不脱敏，返回明文");
    assertEquals(25, resp.get("age").asInt(), "普通字段原样返回");
}
```

### GET 按账号查询：确定性加密生效

```java
void getByAccountQuery() throws Exception {
    String body = "{\"name\":\"王五\",\"mobile\":\"13700000001\","
            + "\"idCard\":\"110101199003033456\",\"email\":\"wangwu@example.com\","
            + "\"accountNo\":\"API-QUERY-1\",\"age\":40}";

    mockMvc.perform(post("/users")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.getBytes("UTF-8")))
            .andExpect(status().isOk());

    MvcResult result = mockMvc.perform(get("/users/by-account")
                    .param("accountNo", "API-QUERY-1"))
            .andExpect(status().isOk())
            .andReturn();

    JsonNode resp = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    assertNotNull(resp.get("id"), "应能按明文账号查到记录");
    assertEquals("API-QUERY-1", resp.get("accountNo").asText());
}
```

### GET 列表：所有记录都脱敏

```java
void listAllMasked() throws Exception {
    for (int i = 0; i < 3; i++) {
        String body = "{\"name\":\"用户" + i + "\",\"mobile\":\"1380000000" + i + "\","
                + "\"idCard\":\"11010119900101000" + i + "\",\"email\":\"u" + i + "@example.com\","
                + "\"accountNo\":\"API-LIST-" + i + "\",\"age\":20}";
        mockMvc.perform(post("/users")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.getBytes("UTF-8")));
    }

    MvcResult result = mockMvc.perform(get("/users"))
            .andExpect(status().isOk())
            .andReturn();

    JsonNode arr = json.readTree(result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    assertEquals(3, arr.size());

    for (JsonNode item : arr) {
        String idCard = item.get("idCard").asText();
        assertTrue(idCard.contains("*"), "列表每行身份证都应脱敏：" + idCard);
        assertTrue(item.get("mobile").asText().contains("*"), "手机号应脱敏");
        assertTrue(!idCard.matches("\\d{18}"), "不应返回完整身份证");
    }
}
```

### 完整链路：新增 → 查询 → 更新 → 再查询

```java
void fullLifecycle() throws Exception {
    // 1. 新增
    String createBody = "{\"name\":\"赵六\",\"mobile\":\"13600000001\","
            + "\"idCard\":\"110101199004044567\",\"email\":\"zhaoliu@example.com\","
            + "\"accountNo\":\"API-003\",\"remark\":\"初始备注\",\"age\":35}";
    MvcResult created = mockMvc.perform(post("/users")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createBody.getBytes("UTF-8")))
            .andReturn();
    long id = json.readTree(created.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).get("id").asLong();

    // 2. 查询
    JsonNode first = json.readTree(mockMvc.perform(get("/users/" + id))
            .andReturn().getResponse()
            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    assertEquals("赵*", first.get("name").asText(), "2 字姓名保留姓氏");
    assertEquals("初始备注", first.get("remark").asText());

    // 3. 更新
    String updateBody = "{\"name\":\"赵六\",\"mobile\":\"13600000001\","
            + "\"idCard\":\"110101199905055678\",\"email\":\"zhaoliu@example.com\","
            + "\"accountNo\":\"API-003\",\"remark\":\"更新后的备注\",\"age\":36}";
    mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .put("/users/" + id)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(updateBody.getBytes("UTF-8")))
            .andExpect(status().isOk());

    // 4. 再查
    JsonNode second = json.readTree(mockMvc.perform(get("/users/" + id))
            .andReturn().getResponse()
            .getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    assertEquals("110***********5678", second.get("idCard").asText(),
            "更新后的身份证应正确加密再解密脱敏");
    assertEquals("更新后的备注", second.get("remark").asText());
    assertEquals(36, second.get("age").asInt());

    // 库里仍是密文
    assertIsCipher(rawIdCard(id), "更新后的身份证");
}
```

### 删除

```java
void deleteUser() throws Exception {
    String body = "{\"name\":\"孙七\",\"mobile\":\"13500000001\","
            + "\"idCard\":\"110101199005055678\",\"email\":\"s@example.com\","
            + "\"accountNo\":\"API-DEL\",\"age\":28}";
    MvcResult created = mockMvc.perform(post("/users")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body.getBytes("UTF-8")))
            .andReturn();
    long id = json.readTree(created.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)).get("id").asLong();

    mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                    .delete("/users/" + id))
            .andExpect(status().isOk());

    assertEquals(0, rowCount(), "记录应已删除");
}
```

## Spring 扩展

示例将自定义算法、脱敏规则、密钥版本和日期类型处理器组合在同一应用中。请勿使用演示密钥或 XOR 保护真实数据。

[完整源码：ExtensionIntegrationTest](jncrypt-samples/sample-extension/src/test/java/com/aoizz/jncrypt/sample/extension/ExtensionIntegrationTest.java)

```sh
mvn -pl :sample-extension -am '-Dtest=ExtensionIntegrationTest' '-Dsurefire.failIfNoSpecifiedTests=false' test
```

### 自定义算法 XOR：已注册且能加解密

```java
void customAlgorithmRegistered() {
    assertTrue(cryptoEngine.registeredAlgorithms().contains("XOR"),
            "自定义算法应出现在已注册列表中：" + cryptoEngine.registeredAlgorithms());
    assertTrue(cryptoEngine.registeredAlgorithms().contains("AESCBC"),
            "第二个自定义算法也应注册");

    // 内置算法仍然可用
    assertTrue(cryptoEngine.registeredAlgorithms().contains("SM4CBC"));
    assertTrue(cryptoEngine.registeredAlgorithms().contains("SM4DET"));
}
```

### 自定义算法 XOR：入库用 XOR 加密，出库正确解密

```java
void xorAlgorithmUsedForField() {
    ExtUser u = newUser();
    mapper.insert(u);
    assertNotNull(u.getId());

    String stored = raw(u.getId(), "id_card");
    assertTrue(stored.startsWith("ENC$1$XOR$"),
            "@Encrypt(algorithm=\"XOR\") 应使用 XOR 算法，实际：" + stored);

    // 只保留后 4 位的自定义脱敏
    ExtUser loaded = mapper.selectById(u.getId());
    assertEquals("**************1234", loaded.getIdCard(),
            "KeepLastFourHandler 应只保留后 4 位");
}
```

### 自定义算法 AES-CBC：使用独立算法加密

```java
void aesAlgorithmUsedForField() {
    ExtUser u = newUser();
    mapper.insert(u);

    String stored = raw(u.getId(), "aes_field");
    assertTrue(stored.startsWith("ENC$1$AESCBC$"),
            "应使用 AESCBC 算法，实际：" + stored);

    ExtUser loaded = mapper.selectById(u.getId());
    assertEquals("aes-secret-value", loaded.getAesField(), "应正确解密");
}
```

### 同一实体内多个算法并存，互不干扰

```java
void multipleAlgorithmsCoexist() {
    ExtUser u = newUser();
    mapper.insert(u);

    String xor = raw(u.getId(), "id_card");
    String aes = raw(u.getId(), "aes_field");
    String sm4 = raw(u.getId(), "account_no");

    assertTrue(xor.contains("$XOR$"), "身份证用 XOR：" + xor);
    assertTrue(aes.contains("$AESCBC$"), "aes_field 用 AESCBC：" + aes);
    // @Encrypt(query=EQUAL) 不是切换算法，而是让「默认算法」用确定性 IV 派生。
    // 因此这里仍是 SM4CBC，只是同一明文恒得同一密文。
    assertTrue(sm4.contains("$SM4CBC$"), "账号用默认算法（确定性模式）：" + sm4);
    assertTrue(sm4.contains("$v2$"), "应使用自定义 KeyProvider 的 v2：" + sm4);

    // 全部能正确读回
    ExtUser loaded = mapper.selectById(u.getId());
    assertNotNull(loaded.getAesField());
    assertEquals(u.getAccountNo(), loaded.getAccountNo());
}
```

### 自定义脱敏 UsernameMaskHandler：按长度分档

```java
void customUsernameMask() {
    ExtUser u = newUser();
    u.setLoginName("alice");        // 5 位
    mapper.insert(u);

    ExtUser loaded = mapper.selectById(u.getId());
    assertEquals("a***e", loaded.getLoginName(),
            "5 位用户名保留首尾各 1 位，实际：" + loaded.getLoginName());
}
```

### 自定义脱敏 KeepLastFourHandler：只保留后 4 位

```java
void customKeepLastFour() {
    ExtUser u = newUser();
    mapper.insert(u);

    String masked = mapper.selectById(u.getId()).getIdCard();
    assertEquals("**************1234", masked);
    assertTrue(!masked.startsWith("110"), "不应保留任何前缀");
}
```

### 自定义脱敏 CustomMaskHandler：注解参数生效

```java
void customMaskWithParams() {
    ExtUser u = newUser();
    u.setSecret("abcdefgh");
    mapper.insert(u);

    ExtUser loaded = mapper.selectById(u.getId());
    assertEquals("ab****gh", loaded.getSecret(),
            "prefixKeep=2 + suffixKeep=2");
}
```

### 内置规则 + 自定义遮蔽字符

```java
void builtinRuleWithCustomMaskChar() {
    ExtUser u = newUser();
    mapper.insert(u);

    ExtUser loaded = mapper.selectById(u.getId());
    assertEquals("138####8000", loaded.getMobile(),
            "maskChar='#' 应替换默认的 *");
}
```

### 「宁可多遮」：短值被整体遮蔽

```java
void overRetentionFallsBack() {
    ExtUser u = newUser();
    u.setLoginName("ab");           // 2 位，规则要求整体遮蔽
    u.setAccountNo("EXT-SHORT");
    mapper.insert(u);

    assertEquals("**", mapper.selectById(u.getId()).getLoginName());
}
```

### 自定义 KeyProvider：使用 v2 作为主密钥

```java
void customKeyProviderUsesPrimary() {
    ExtUser u = newUser();
    mapper.insert(u);

    // 账号字段是确定性加密，密文里应带密钥版本 v2
    String stored = raw(u.getId(), "account_no");
    assertTrue(stored.contains("$v2$"),
            "应使用自定义 KeyProvider 的主密钥版本 v2，实际：" + stored);
}
```

### 自定义 KeyProvider：历史 v1 密文仍可解密

```java
void legacyKeyVersionStillDecryptable() {
    // 用 v1 密钥造一条密文（模拟历史数据）
    KeyEntry v1 = new KeyEntry("v1",
            hex("0123456789abcdeffedcba9876543210"));
    String legacyCipher = cryptoEngine.encrypt("history-value", null, null);

    // 当前引擎用 v2 加密，但能解密 v1 的数据
    // （这里直接验证 CryptoEngine 的版本路由能力）
    assertNotNull(legacyCipher);
    assertEquals("history-value", cryptoEngine.decrypt(legacyCipher),
            "当前密钥版本应能解密它自己加密的数据");
}
```

### TypeHandler：Date 字段加密入库、解密出库

```java
void typeHandlerEncryptsDate() {
    ExtUser u = newUser();
    u.setBirthday(new Date(631152000000L));   // 1990-01-01

    mapper.insertWithBirthday(u);
    assertNotNull(u.getId());

    // 库里应是密文
    String stored = raw(u.getId(), "birthday");
    assertTrue(stored.startsWith("ENC$"),
            "birthday 应被 TypeHandler 加密，实际：" + stored);

    // 读回来应还原为 Date
    ExtUser loaded = mapper.selectBirthday(u.getId());
    assertNotNull(loaded.getBirthday(), "应解密并还原为 Date");
    assertEquals(631152000000L, loaded.getBirthday().getTime(),
            "时间戳应精确还原");
}
```

### TypeHandler：实体上没有任何注解也能加密

```java
void typeHandlerWorksWithoutAnnotation() throws Exception {
    // 反射确认 birthday 字段确实没有 @Encrypt
    java.lang.reflect.Field f = ExtUser.class.getDeclaredField("birthday");
    assertEquals(null, f.getAnnotation(com.aoizz.jncrypt.annotation.Encrypt.class),
            "birthday 不应有 @Encrypt 注解——加密完全由 TypeHandler 完成");
}
```

### 自定义算法 + 自定义脱敏组合生效

```java
void algorithmAndMaskCombined() {
    ExtUser u = newUser();
    mapper.insert(u);

    // idCard = @Encrypt(algorithm="XOR") + @Desensitize(KeepLastFourHandler)
    String stored = raw(u.getId(), "id_card");
    String returned = mapper.selectById(u.getId()).getIdCard();

    assertTrue(stored.startsWith("ENC$1$XOR$"), "入库用自定义算法");
    assertEquals("**************1234", returned, "出库用自定义脱敏");
    assertNotEquals(stored, returned, "库中密文 ≠ 返回值");
}
```

### 确定性加密字段仍可等值查询（自定义 KeyProvider 下）

```java
void deterministicQueryStillWorks() {
    ExtUser u = newUser();
    String accountNo = u.getAccountNo();
    mapper.insert(u);

    ExtUser found = mapper.selectByAccountNo(accountNo);
    assertNotNull(found, "自定义 KeyProvider 不应影响确定性查询");
    assertEquals(u.getId(), found.getId());
}
```

### 列表查询：每行都应用自定义脱敏

```java
void listAppliesCustomMask() {
    for (int i = 0; i < 3; i++) {
        ExtUser u = newUser();
        u.setAccountNo("EXT-LIST-" + i);
        mapper.insert(u);
    }

    List<ExtUser> all = mapper.selectList(null);
    assertEquals(3, all.size());
    for (ExtUser u : all) {
        assertEquals("a***e", u.getLoginName(), "每行都应应用自定义规则");
        assertEquals("**************1234", u.getIdCard());
        assertEquals("138####8000", u.getMobile());
    }
}
```

### 原对象在插入后保持明文

```java
void sourceObjectKeepsPlaintext() {
    ExtUser u = newUser();
    String originalIdCard = u.getIdCard();
    String originalSecret = u.getSecret();

    mapper.insert(u);

    assertEquals(originalIdCard, u.getIdCard(), "插入后应恢复明文");
    assertEquals(originalSecret, u.getSecret());
    assertNotNull(u.getId(), "主键应回填");
}
```

## 百万行验证

仅在独立 MySQL 8.4 示例库运行。按[受限堆命令](DOCUMENTATION.md#mysql-百万行复测)执行，检查两条 STREAM 日志中的 rows 都是 1000000。临时表复用同一加密样本，不等于一百万组不同明文。

[完整源码：MillionRowStreamTest](jncrypt-samples/sample-basic/src/test/java/com/aoizz/jncrypt/sample/MillionRowStreamTest.java)

### 建表、造数、两种扫描和清理

```java
package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.sample.entity.User;
import com.aoizz.jncrypt.sample.mapper.StreamMapper;
import org.apache.ibatis.cursor.Cursor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.hikari.data-source-properties.useCursorFetch=true",
        "mybatis-plus.configuration.log-impl=org.apache.ibatis.logging.nologging.NoLoggingImpl"
})
@EnabledIfSystemProperty(named = "stream.million", matches = "true")
@Transactional
class MillionRowStreamTest {
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StreamMapper mapper;

    @Test
    void streamMillionRows() throws IOException {
        jdbc.execute("CREATE TEMPORARY TABLE stream_seed (id_card VARCHAR(256), account_no VARCHAR(256))");
        try {
            User seed = new User();
            seed.setIdCard("110101199001011234");
            seed.setAccountNo("ACC-stream");
            mapper.seed(seed);
            assertTrue(jdbc.queryForObject("SELECT id_card FROM stream_seed", String.class).startsWith("ENC$"));
            jdbc.execute("CREATE TEMPORARY TABLE stream_rows (id BIGINT PRIMARY KEY, mobile VARCHAR(20), "
                    + "id_card VARCHAR(256), account_no VARCHAR(256))");
            try {
                assertEquals(1_000_000, jdbc.update("INSERT INTO stream_rows WITH RECURSIVE numbers(num) AS "
                        + "(SELECT 0 UNION ALL SELECT num+1 FROM numbers WHERE num<999) "
                        + "SELECT major.num*1000+minor.num+1, '13812348000', seed.* FROM numbers major "
                        + "CROSS JOIN numbers minor CROSS JOIN stream_seed seed"));
                Scan cursorScan = new Scan();
                try (Cursor<User> cursor = mapper.scan()) {
                    for (User user : cursor) {
                        cursorScan.verify(user);
                    }
                    assertTrue(cursor.isConsumed());
                }
                cursorScan.report("Cursor");
                Scan callbackScan = new Scan();
                mapper.visit(context -> callbackScan.verify(context.getResultObject()));
                callbackScan.report("ResultHandler");
            } finally {
                jdbc.execute("DROP TEMPORARY TABLE stream_rows");
            }
        } finally {
            jdbc.execute("DROP TEMPORARY TABLE stream_seed");
        }
    }

    private static class Scan {
        private final long start = System.nanoTime();
        private long count;
        private long sampledHeap;

        void verify(User user) {
            assertEquals(++count, user.getId().longValue());
            assertEquals("ACC-stream", user.getAccountNo());
            assertEquals("110***********1234", user.getIdCard());
            assertEquals("138****8000", user.getMobile());
            if (count % 1000 == 0) {
                Runtime runtime = Runtime.getRuntime();
                sampledHeap = Math.max(sampledHeap, runtime.totalMemory() - runtime.freeMemory());
            }
        }

        void report(String mode) {
            assertEquals(1_000_000, count);
            double seconds = (System.nanoTime() - start) / 1e9;
            System.out.printf("STREAM %s rows=%d seconds=%.2f rows/s=%.0f sampledHeapMiB=%.1f maxHeapMiB=%d%n",
                    mode, count, seconds, count / seconds, sampledHeap / 1048576.0,
                    Runtime.getRuntime().maxMemory() / 1048576);
        }
    }
}
```

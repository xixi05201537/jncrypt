warning: in the working copy of 'PUBLISHING.md', LF will be replaced by CRLF the next time Git touches it
# 发布到 Maven Central

## GitHub Actions 发布（推荐）

1. 创建环境 `maven-central`，限制为受保护的版本标签并启用人工审批。仅在该环境配置发布所需的 Secrets：
   - 必填：`CENTRAL_USERNAME`、`CENTRAL_PASSWORD`（用户令牌的两部分）和 `GPG_PRIVATE_KEY`（ASCII 装甲签名私钥）。
   - 按需填写：私钥有口令时，必须配置对应的 `GPG_PASSPHRASE`；无口令时不创建该项，不要填写占位值。签名始终必需，签名失败不会上传。
2. 将父项目和各模块同步改为正式版本，再推送同版本标签（例如 v0.1.1）。不要重复发布 0.1.0；旧的 upload-central.ps1 仅适用于首次发布副本。
3. 工作流测试、签名并上传到 VALIDATED 后停止。在 Central Portal 核对坐标，确认后手动发布。验证下载后再创建 GitHub Release。

## 手动发布参考（以首次发布为例）

本文档是**可执行的操作手册**，按顺序做完即可发布。

目标坐标：

```xml
<dependency>
    <groupId>com.aoizz</groupId>
    <artifactId>jncrypt-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

---

## 前置条件检查

| 项 | 状态 | 说明 |
|---|---|---|
| LICENSE 文件 | ✅ 已添加 | Apache 2.0 |
| pom 元数据 | ✅ 已配置 | name / description / url / licenses / developers / scm |
| sources jar | ✅ 已配置 | `maven-source-plugin` |
| javadoc jar | ✅ 已配置 | `maven-javadoc-plugin` |
| GPG 签名 | ✅ 已配置 | `maven-gpg-plugin` |
| groupId 验证 | ⬜ **待你操作** | 需证明拥有 `aoizz.com` |

---

## 第一步：验证域名所有权

Maven Central 要求 `com.aoizz` 这个 groupId 能证明属于你。

### 1.1 注册 Central Portal 账号

访问 https://central.sonatype.com/

用 GitHub 账号登录（推荐，与你现有账号一致）。

### 1.2 创建命名空间

进入 **Namespaces** → 点 **Add Namespace** → 输入 `com.aoizz`

系统会给你一个验证值，形如：

```
Verification Key: 8b3c5d2e-1a4f-4b7c-9d8e-2f1a3b5c7d9e
```

### 1.3 添加 DNS TXT 记录

在你管理 `aoizz.com` DNS 的地方（阿里云 / Cloudflare / 腾讯云等）添加：

| 类型 | 主机记录 | 记录值 |
|---|---|---|
| TXT | `@` | `8b3c5d2e-1a4f-4b7c-9d8e-2f1a3b5c7d9e` |

> 有些平台要求主机记录填完整域名 `aoizz.com`，视平台而定。
>
> 如果你只能操作子域名，也可以验证 `com.aoizz` 的子域形式，
> 但通常需要一个真实存在的已被验证的父域。

### 1.4 验证生效

```bash
nslookup -type=TXT aoizz.com
```

看到你填的值后，回 Central Portal 点 **Verify Namespace**。

DNS 传播可能需要几分钟到几小时。

---

## 第二步：配置 GPG 密钥

Central 要求所有产物都有 `.asc` 签名。

### 2.1 检查是否已有密钥

```bash
gpg --list-secret-keys --keyid-format LONG
```

有输出就跳到 2.3。

### 2.2 生成新密钥

```bash
gpg --full-generate-key
```

选择：

| 提示 | 选择 |
|---|---|
| Please select what kind of key | `RSA and RSA`（第 1 项） |
| What keysize | `4096` |
| How long valid | `0`（永不过期） |
| Real name | 你的名字 |
| Email | 你的邮箱 |
| Passphrase | **记住它**，后面要用 |

### 2.3 获取密钥 ID

```bash
gpg --list-secret-keys --keyid-format LONG
```

输出中 `/XXXXXXXXXXXXXXXX` 那一段就是 Key ID：

```
sec   rsa4096/3AB5C7D9E1F2A3B4 2026-12-11 [SC]
       ^^^^^^^^^^^^^^^^ 这就是 Key ID
```

### 2.4 上传公钥到密钥服务器

Central 会从公钥服务器校验签名：

```bash
gpg --keyserver keyserver.ubuntu.com --send-keys 3AB5C7D9E1F2A3B4
gpg --keyserver keys.openpgp.org --send-keys 3AB5C7D9E1F2A3B4
```

> 如果第一个超时，试试第二个。国内网络访问 keyserver 可能不稳定，
> 可以用 `hkps://keyserver.ubuntu.com` 或换用代理。

---

## 第三步：配置 Maven 凭据

### 3.1 获取 Central 发布 token

在 Central Portal → **Account** → **Generate User Token**

会得到一对用户名密码：

```
Username: AbCdEfGh
Password: /very/long/base64/string...
```

这是 token，**不是**你的登录密码。

### 3.2 凭据

使用项目的 central-settings.xml（通过 -s 指定），仅在上传时通过环境变量 CENTRAL_USERNAME 和 CENTRAL_PASSWORD 提供 Token 的两部分。签名使用本机 GPG Agent，不把口令写入文件或命令。仅本地演练无需 Token。

## 第四步：修改版本号

发布正式版前，把 `SNAPSHOT` 去掉：

```xml
<!-- pom.xml 第 10 行 -->
<version>0.1.0</version>
```

---

## 第五步：本地签名和打包

在正式版本号的工作副本根目录执行，确保 mvn 和 gpg 在 PATH 中。多密钥时额外指定 -Dgpg.keyname=完整指纹。

    mvn -s central-settings.xml -Prelease -pl jncrypt-core,jncrypt-spring-boot-starter -am clean verify
    mvn -s central-settings.xml -Prelease -pl jncrypt-core,jncrypt-spring-boot-starter -am -DskipUpload=true -Dmaven.install.skip=true deploy

第二条必须保留 skipUpload=true。不要用 Maven 离线模式，离线会直接跳过打包插件。检查 target/central-publishing/central-bundle.zip，仅包含父 POM、核心和 Starter 的构件、源码、Javadoc、签名与校验文件。确认日志显示跳过上传。

## 第六步：上传与发布分开确认

获得上传授权后，可在 Central Portal 手动上传已核验的 ZIP。或在同一发布副本中配置 Token 后执行：

    mvn -s central-settings.xml -Prelease -pl jncrypt-core,jncrypt-spring-boot-starter -am clean deploy

两种方式只选其一。插件关闭自动发布，等待中央仓库验证。获得正式发布确认后，才在 Portal 核对版本与构件并点击 Publish。

## 第七步：验证发布结果

### 7.1 等待同步后访问

```
https://repo1.maven.org/maven2/com/aoizz/jncrypt-spring-boot-starter/0.1.0/
```

应能看到 jar / pom / sources / javadoc 及各自的 `.asc`。

### 7.2 在新项目里拉取测试

清掉本地缓存：

```bash
rm -rf ~/.m2/repository/com/aoizz
```

新建一个空目录，写一个只声明依赖的 pom：

```xml
<dependency>
    <groupId>com.aoizz</groupId>
    <artifactId>jncrypt-spring-boot-starter</artifactId>
    <version>0.1.0</version>
</dependency>
```

```bash
mvn dependency:resolve
```

能下载成功就说明发布完成。

---

## 常见问题

### 发布被拒绝：`Missing signature`

GPG 签名没生成。检查：

```bash
gpg --list-secret-keys          # 有无密钥
mvn -Prelease -pl jncrypt-core,jncrypt-spring-boot-starter -am verify
```

### 发布被拒绝：`Invalid signature` / `Could not find public key`

公钥没上传到 keyserver。重试：

```bash
gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
```

上传后可能需要几分钟才生效。

### 发布被拒绝：`Invalid POM` / `Missing required metadata`

pom 元数据不全。Central 要求这六项：

```bash
mvn help:effective-pom -pl jncrypt-core | grep -A2 -E "licenses|developers|scm|url"
```

### GPG 报错 `gpg: signing failed: Inappropriate ioctl for device`

本地签名时检查 GPG Agent 能否正常弹出口令输入窗口。GitHub Actions 无法交互输入；如果私钥有口令，请核对 `maven-central` 环境的 `GPG_PASSPHRASE`。不要把口令写入 POM 或 settings.xml。

### 想撤回已发布的版本

**Maven Central 的正式版本不能删除。** 只能：

1. 发布一个新的修复版本，在 README 里标注旧版本有缺陷；
2. 联系 Sonatype 支持（仅在极端情况，如法律问题）。

这是 Central 的硬规则，发布前务必在本地验证充分。

---

## 版本管理约定

| 阶段 | 版本号 | 说明 |
|---|---|---|
| 开发中 | `0.1.1-SNAPSHOT` | 可覆盖，随意发布 |
| 首次正式 | `0.1.0` | 不可撤回 |
| 修复 | `0.1.1` | |
| 新功能 | `0.2.0` | |
| 不兼容更改 | `1.0.0` | |

发布新版本只需改 `<version>`，然后重复第五、六步。

---

## 一页速查

本地验证见第五步，上传和正式发布见第六步。

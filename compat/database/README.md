# P1 / P2 数据库回归

2026-12-12，Docker Desktop Linux x86_64、JDK 17、MyBatis 3.5.19。以下为真实实例，未以 H2 模拟。版本为本次镜像标签或服务端报告值。

| 数据库 | 本次版本 / 模式 | 结果 |
|---|---|---|
| Oracle | Free 23.26.4.0.0 | 事务组通过 |
| DM8 | 8.1.4.6 | 事务组通过 |
| openGauss | 5.0.0 | 事务组通过 |
| OceanBase | CE MySQL 租户，镜像摘要见 docker.ps1 | 事务组通过 |
| TiDB | 8.5.0 | 事务组通过 |
| PolarDB | PG 本地版 17.12.1.0，非云实例 | 事务组通过 |
| ClickHouse | 24.8.14.39 | 分析组通过 |
| Doris | 4.1.5 | 分析组通过 |
| StarRocks | 3.3-latest | 分析组通过 |
| SQL Server、Db2 | 已拉取镜像，许可待确认 | 未实测 |
| KingbaseES、GaussDB | 待提供可用测试实例及对应 JDBC 驱动 | 未实测 |

两组均覆盖 MyBatis 注解写入、入参恢复、数据库原始密文、中文和 Emoji 长字符串、NULL、脱敏、确定性等值正反例、重复查询、双密钥 IN 查询及历史解密。事务组增加 JDBC 批量写入后回滚、修改、删除和提交。分析组使用 MergeTree 或 Duplicate Key，不验证事务、更新及删除。未覆盖并发压力、二级缓存、多数据源切换、全版本和全部 SQL 语法。

## 使用

Spring Boot 可选设置 jncrypt.mybatis.database-type=AUTO，或显式使用表中的产品标识（见 check.ps1 的 ValidateSet）。未设置时不注册 DatabaseIdProvider；已有自定义 Provider 时不覆盖。原生 MyBatis 可显式使用 JncryptDatabaseIdProvider。返回的 databaseId 是小写英文名，可用于 mapper XML 的 databaseId 分支。不会改写业务 SQL、建表或改变既有字段类型。

本次 OceanBase、StarRocks、Doris 通过 MySQL 驱动仅报告 MySQL；openGauss、PolarDB 仅报告 PostgreSQL。使用专属 SQL 时显式指定 OCEANBASE、STARROCKS、DORIS、OPENGAUSS 或 POLARDB。同一应用有多种数据库时不要用全局显式值覆盖所有工厂。GaussDB 和 openGauss 不是同一项。POLARDB 对应 PG 版，OCEANBASE 对应 MySQL 兼容模式。

DatabaseDialect.cipherColumn 仅提供建表类型建议，长度按最终密文计算。示例使用 1600 字符的列，MyBatis 的 jdbcTypeForNull=VARCHAR；实际项目优先对可空加密字段显式指定 jdbcType=VARCHAR。Oracle 空字符串、LOB 等值比较和各库索引长度须独立处理。

## 复跑

在仓库根目录使用 PowerShell 7、JDK 17、Maven 和 Docker Desktop。先执行下面两条命令以准备核心类与 MyBatis 依赖：

    mvn -pl jncrypt-core -am install
    mvn -f compat/mybatis-3519/pom.xml test
    ./compat/database/docker.ps1 -Database TIDB,CLICKHOUSE

不传参数时依次运行九种库。脚本从 Maven Central 缓存 JDBC 驱动到 target，容器仅绑定回环地址随机端口，退出时删除自身创建的容器及匿名卷，镜像保留。openGauss 需要 SYS_NICE。DM8 须先从达梦获取并 docker load 对应发行包 dm8_20241022_x86_rh6_64_single.tar。

其余实例或自备驱动通过 check.ps1 运行。仅使用隔离测试库，提供建表、增删改查、删表权限；每次创建随机表，结束后删除。设置环境变量 JNC_URL、JNC_USER、JNC_PASSWORD 后执行，例如：

    ./compat/database/check.ps1 -Database SQLSERVER -Driver com.microsoft.sqlserver.jdbc.SQLServerDriver -DriverClasspath C:/jdbc/mssql-jdbc.jar

驱动类名、URL、依赖按实际厂商版本填写。不同驱动分进程运行，避免 org.postgresql.Driver 同名冲突。以 PASS 及进程退出码为准，不能将枚举注册或编译成功视作数据库通过。

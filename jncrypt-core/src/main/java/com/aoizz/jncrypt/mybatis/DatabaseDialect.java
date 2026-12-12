package com.aoizz.jncrypt.mybatis;

import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.Locale;

public enum DatabaseDialect {
    ORACLE, SQLSERVER, DB2, DM8, KINGBASE, OPENGAUSS, OCEANBASE, TIDB,
    GAUSSDB, POLARDB, CLICKHOUSE, DORIS, STARROCKS, MYSQL, POSTGRESQL, GENERIC;

    public static DatabaseDialect detect(DatabaseMetaData metadata) throws SQLException {
        return identify(metadata.getDatabaseProductName(), metadata.getDatabaseProductVersion());
    }

    public static DatabaseDialect identify(String product, String version) {
        String info = (product + " " + version).toUpperCase(Locale.ROOT).replace(" ", "");
        for (DatabaseDialect dialect : values()) {
            if (info.contains(dialect.name())) {
                return dialect;
            }
        }
        if (info.startsWith("DMDBMS") || info.startsWith("DMDBSERVER")) {
            return DM8;
        }
        return GENERIC;
    }

    public String cipherColumn(int length) {
        if (length < 1) {
            throw new IllegalArgumentException("密文列长度必须为正数");
        }
        switch (this) {
            case CLICKHOUSE:
                return "Nullable(String)";
            case ORACLE:
                return length > 4000 ? "CLOB" : "VARCHAR2(" + length + " BYTE)";
            case SQLSERVER:
                return "VARCHAR(" + (length > 8000 ? "MAX" : length) + ") COLLATE Latin1_General_100_BIN2";
            case MYSQL:
            case OCEANBASE:
            case TIDB:
                return (length > 16383 ? "LONGTEXT" : "VARCHAR(" + length + ")")
                        + " CHARACTER SET utf8mb4 COLLATE utf8mb4_bin";
            default:
                return "VARCHAR(" + length + ")";
        }
    }

    public String quote(String identifier) {
        if (!identifier.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("只接受单个简单标识符");
        }
        switch (this) {
            case SQLSERVER:
                return "[" + identifier + "]";
            case TIDB:
            case MYSQL:
            case OCEANBASE:
            case CLICKHOUSE:
            case DORIS:
            case STARROCKS:
                return "`" + identifier + "`";
            default:
                return '"' + identifier + '"';
        }
    }
}

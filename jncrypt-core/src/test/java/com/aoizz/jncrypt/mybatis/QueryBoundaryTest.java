package com.aoizz.jncrypt.mybatis;

import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.SqlCommandType;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.PatternSyntaxException;

import static org.junit.jupiter.api.Assertions.*;

class QueryBoundaryTest {
    private MappedStatement statement(String id, SqlCommandType command) {
        return new MappedStatement.Builder(new Configuration(), id, parameter -> null, command).build();
    }

    @Test
    void exclusionsOverrideIncludesAndBlankPatternsAreIgnored() {
        StatementFilter filter = StatementFilter.of(Collections.singleton("users.privateData"),
                Arrays.asList(null, " ", " users[.]internal.* "), Collections.singleton("users[.].*"));
        assertTrue(filter.allow(statement("users.all", SqlCommandType.SELECT)));
        assertFalse(filter.allow(statement("users.privateData", SqlCommandType.SELECT)));
        assertFalse(filter.allow(statement("users.internalList", SqlCommandType.SELECT)));
        assertFalse(filter.allow(statement("other.users.all", SqlCommandType.SELECT)));
        assertTrue(StatementFilter.of(null, null, Collections.emptyList()).allow(statement("any", SqlCommandType.UPDATE)));
        assertThrows(PatternSyntaxException.class, () -> StatementFilter.of(null, Collections.singleton("["), null));
    }

    @ParameterizedTest
    @CsvSource({"SELECT,true", "UNKNOWN,true", "DELETE,false", "INSERT,false", "UPDATE,false"})
    void readOnlyHonorsDelegate(SqlCommandType type, boolean allowed) {
        StatementFilter filter = StatementFilter.readOnly(mapped -> !mapped.getId().equals("excluded"));
        assertEquals(allowed, filter.allow(statement("visible", type)));
        assertFalse(filter.allow(statement("excluded", type)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"select 1", "name LIKE #{name}", "id > 3"})
    void noEqualityColumns(String sql) {
        assertTrue(ParamColumnBinder.parse(sql).isEmpty());
        assertTrue(ParamColumnBinder.parseConditionColumns(sql).isEmpty());
    }

    @Test
    void preservesColumnOrderAndStripsParameterPaths() {
        Map<String, String> parsed = ParamColumnBinder.parse(
                "u.[account_no] = #{probe.accountNo,jdbcType=VARCHAR} AND tenant != #{tenantId}");
        assertEquals("account_no", parsed.get("accountno"));
        assertEquals("tenant", parsed.get("tenantid"));
        assertThrows(UnsupportedOperationException.class, parsed::clear);
        List<String> ordered = ParamColumnBinder.parseConditionColumns("u.[account_no] = ? AND tenant <> ? AND tenant = ?");
        assertEquals(Arrays.asList("account_no", "tenant", "tenant"), ordered);
        assertThrows(UnsupportedOperationException.class, ordered::clear);
    }

    @ParameterizedTest
    @CsvSource({"ORACLE,4000,VARCHAR2(4000 BYTE)", "ORACLE,4001,CLOB", "CLICKHOUSE,1,Nullable(String)",
            "SQLSERVER,8000,VARCHAR(8000) COLLATE Latin1_General_100_BIN2",
            "SQLSERVER,8001,VARCHAR(MAX) COLLATE Latin1_General_100_BIN2",
            "MYSQL,16383,VARCHAR(16383) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin",
            "TIDB,16384,LONGTEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_bin", "GENERIC,64,VARCHAR(64)"})
    void columnWidthThresholds(DatabaseDialect dialect, int size, String expected) {
        assertEquals(expected, dialect.cipherColumn(size));
        assertThrows(IllegalArgumentException.class, () -> dialect.cipherColumn(0));
    }

    @Test
    void quotesSingleIdentifierOnly() {
        assertEquals("[order]", DatabaseDialect.SQLSERVER.quote("order"));
        assertEquals("`order`", DatabaseDialect.MYSQL.quote("order"));
        assertEquals("\"order\"", DatabaseDialect.GENERIC.quote("order"));
        assertThrows(IllegalArgumentException.class, () -> DatabaseDialect.GENERIC.quote("schema.table"));
    }
}

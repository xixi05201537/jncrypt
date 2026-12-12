package com.aoizz.jncrypt.mybatis;

import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseDialectTest {
    @Test
    void explicitTypeDoesNotOpenAConnection() throws SQLException {
        for (DatabaseDialect dialect : DatabaseDialect.values()) {
            String name = dialect.name().toLowerCase(Locale.ROOT);
            assertEquals(name, new JncryptDatabaseIdProvider(name).getDatabaseId(null));
            assertFalse(dialect.cipherColumn(1600).isEmpty());
            assertThrows(IllegalArgumentException.class, () -> dialect.quote("id; drop"));
        }
        assertThrows(IllegalArgumentException.class, () -> new JncryptDatabaseIdProvider("invalid"));
    }

    @Test
    void detectsProductAndVersionWithoutGuessingCompatibleVendors() throws SQLException {
        assertEquals(DatabaseDialect.SQLSERVER, DatabaseDialect.identify("Microsoft SQL Server", "16"));
        assertEquals(DatabaseDialect.KINGBASE, DatabaseDialect.identify("KingbaseES", "8"));
        assertEquals(DatabaseDialect.GAUSSDB, DatabaseDialect.identify("PostgreSQL", "GaussDB"));
        assertEquals(DatabaseDialect.TIDB, DatabaseDialect.identify("MySQL", "8.0.11-TiDB-v8.5.0"));
        assertEquals(DatabaseDialect.MYSQL, DatabaseDialect.identify("MySQL", "5.7.25"));
        assertEquals("generic", new JncryptDatabaseIdProvider().getDatabaseId(
                new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:dialect", "sa", "")));
    }
}

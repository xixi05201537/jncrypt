package com.aoizz.jncrypt.mybatis;

import org.apache.ibatis.mapping.DatabaseIdProvider;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Properties;

public final class JncryptDatabaseIdProvider implements DatabaseIdProvider {
    private final DatabaseDialect override;

    public JncryptDatabaseIdProvider() {
        this("AUTO");
    }

    public JncryptDatabaseIdProvider(String type) {
        override = "AUTO".equalsIgnoreCase(type) ? null : DatabaseDialect.valueOf(type.toUpperCase(Locale.ROOT));
    }

    @Override
    public void setProperties(Properties properties) {
    }

    @Override
    public String getDatabaseId(DataSource source) throws SQLException {
        if (override != null) {
            return override.name().toLowerCase(Locale.ROOT);
        }
        try (Connection connection = source.getConnection()) {
            return DatabaseDialect.detect(connection.getMetaData()).name().toLowerCase(Locale.ROOT);
        }
    }
}

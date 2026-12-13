package com.aoizz.jncrypt.tk;

import com.aoizz.jncrypt.crypto.BuiltinAlgorithms;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.enums.FailStrategy;
import org.junit.jupiter.api.Test;

import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;

class JdbcReadTest {
    @Test
    void readByIndexNameAndProcedure() throws SQLException {
        CryptoEngine engine = new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("test", "v1"),
                "AESGCM", FailStrategy.NULL);
        AbstractCryptTypeHandler<String> handler = new AbstractCryptTypeHandler<String>(engine, String.class) {
            @Override protected String toStringValue(String value) { return value; }
            @Override protected String fromString(String text) { return text; }
        };
        try (Connection connection = DriverManager.getConnection("jdbc:h2:mem:read");
             PreparedStatement query = connection.prepareStatement("SELECT NULL, '', 'ENC$invalid', ? AS mobile");
             CallableStatement call = connection.prepareCall("{? = call CAST(? AS VARCHAR)}")) {
            handler.setNonNullParameter(query, 1, "secret", null);
            try (ResultSet results = query.executeQuery()) {
                assertTrue(results.next());
                assertNull(handler.getNullableResult(results, 1));
                assertEquals("", handler.getNullableResult(results, 2));
                assertNull(handler.getNullableResult(results, 3));
                assertEquals("secret", handler.getNullableResult(results, "mobile"));
            }
            call.registerOutParameter(1, Types.VARCHAR);
            call.setString(2, engine.encrypt("procedure", null, null));
            call.execute();
            assertEquals("procedure", handler.getNullableResult(call, 1));
        }
    }

    @Test
    void rejectsInvalidLongValues() {
        EncryptLongTypeHandler handler = new EncryptLongTypeHandler();
        assertNull(handler.fromString(null));
        assertNull(handler.fromString(""));
        assertNull(handler.fromString("9223372036854775808"));
        assertEquals(Long.MIN_VALUE, handler.fromString(String.valueOf(Long.MIN_VALUE)));
    }
}

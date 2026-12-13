package com.aoizz.jncrypt.jpa;

import com.aoizz.jncrypt.crypto.BuiltinAlgorithms;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.enums.FailStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class JpaConverterBoundaryTest {
    private static CryptoEngine engine() {
        return new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("test", "v1"),
                "SM4CBC", FailStrategy.THROW);
    }

    static Stream<EncryptedString> converters() {
        CryptoEngine engine = engine();
        return Stream.of(new com.aoizz.jncrypt.jpa.javax.EncryptedConverter(engine),
                new com.aoizz.jncrypt.jpa.javax.SearchableConverter(engine),
                new com.aoizz.jncrypt.jpa.jakarta.EncryptedConverter(engine),
                new com.aoizz.jncrypt.jpa.jakarta.SearchableConverter(engine));
    }

    @ParameterizedTest
    @MethodSource("converters")
    void nullEmptyLegacyAndUnicode(EncryptedString converter) {
        assertNull(converter.convertToDatabaseColumn(null));
        assertNull(converter.convertToEntityAttribute(null));
        assertEquals("", converter.convertToDatabaseColumn(""));
        assertEquals("", converter.convertToEntityAttribute(""));
        assertEquals("legacy", converter.convertToEntityAttribute("legacy"));
        String value = " 订单🧾 ";
        String encrypted = converter.convertToDatabaseColumn(value);
        assertNotEquals(value, encrypted);
        assertEquals(encrypted, converter.convertToDatabaseColumn(encrypted));
        assertEquals(value, converter.convertToEntityAttribute(encrypted));
        assertThrows(IllegalStateException.class, () -> converter.convertToEntityAttribute("ENC$invalid"));
    }

    @Test
    void namespaceUpgradePreservesEqualityAndReadability() {
        CryptoEngine engine = engine();
        EncryptedString oldSearch = new com.aoizz.jncrypt.jpa.javax.SearchableConverter(engine);
        EncryptedString newSearch = new com.aoizz.jncrypt.jpa.jakarta.SearchableConverter(engine);
        assertEquals(oldSearch.convertToDatabaseColumn("lookup"), newSearch.convertToDatabaseColumn("lookup"));
        EncryptedString oldRandom = new com.aoizz.jncrypt.jpa.javax.EncryptedConverter(engine);
        EncryptedString newRandom = new com.aoizz.jncrypt.jpa.jakarta.EncryptedConverter(engine);
        String encrypted = oldRandom.convertToDatabaseColumn("secret");
        assertNotEquals(encrypted, newRandom.convertToDatabaseColumn("secret"));
        assertEquals("secret", newRandom.convertToEntityAttribute(encrypted));
    }

    @Test
    void rejectsPlaintextFallbackOnWrite() {
        CryptoEngine unavailable = new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("test", "v1"),
                "SM4CBC", FailStrategy.RETURN_ORIGINAL) {
            @Override
            public String encrypt(String plain, String algorithm, String mode) {
                return plain;
            }
        };
        EncryptedString converter = new com.aoizz.jncrypt.jpa.javax.EncryptedConverter(unavailable);
        assertThrows(IllegalStateException.class, () -> converter.convertToDatabaseColumn("secret"));
    }
}

package com.aoizz.jncrypt.crypto;

import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.enums.FailStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Base64;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class CryptoBoundaryTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"plain", "ENC$", "ENC$1$", "ENC$1$AESGCM$", "ENC$x$AESGCM$v1$AQ", "ENC$1$AESGCM$v1$!"})
    void rejectsIncompleteEnvelope(String input) {
        assertThrows(IllegalArgumentException.class, () -> CipherText.parse(input));
    }

    @Test
    void envelopePreservesBinaryBodyAndDefaults() {
        String encoded = CipherText.format("custom", null, null, new byte[]{0, -1, 123});
        CipherText parsed = CipherText.parse(encoded);
        assertEquals(1, parsed.formatVersion());
        assertEquals("v1", parsed.keyVersion());
        assertEquals("custom", parsed.algorithm());
        assertArrayEquals(new byte[]{0, -1, 123}, parsed.body());
        assertFalse(parsed.toString().contains(encoded));
        assertFalse(CipherText.isCipher(123));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "  "})
    void missingKeyCannotStart(String input) {
        assertThrows(IllegalArgumentException.class, () -> new StaticKeyProvider(input, "v1"));
    }

    @Test
    void keyMaterialIsCopiedAndVersionIsStable() {
        byte[] original = {5, 2, 9};
        KeyEntry entry = new KeyEntry(null, original);
        original[0] = 0;
        entry.key()[1] = 0;
        assertArrayEquals(new byte[]{5, 2, 9}, entry.key());
        assertEquals(3, entry.length());
        assertEquals("v1", entry.version());
        assertThrows(IllegalArgumentException.class, () -> new KeyEntry("v2", new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> new KeyEntry("v2", null));
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 24, 32})
    void base64KeyWidthsAndRotation(int length) {
        byte[] bytes = new byte[length];
        java.util.Arrays.fill(bytes, (byte) 127);
        String key = Base64.getEncoder().encodeToString(bytes);
        StaticKeyProvider current = new StaticKeyProvider(key, "v2", Collections.singletonMap("v1", "old"));
        assertArrayEquals(bytes, current.primary().key());
        assertSame(current.primary(), current.byVersion(null));
        assertNull(current.byVersion("missing"));
        assertTrue(current.supportsRotation());
        assertFalse(new StaticKeyProvider(key, "v2").supportsRotation());
    }

    @ParameterizedTest
    @EnumSource(BuiltinAlgorithms.class)
    void authenticatedAlgorithmRotationAndWrongKey(BuiltinAlgorithms algorithm) {
        CryptoEngine old = new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("prior", "v1"),
                algorithm.name(), FailStrategy.THROW);
        CryptoEngine current = new CryptoEngine(BuiltinAlgorithms.create(),
                new StaticKeyProvider("current", "v2", Collections.singletonMap("v1", "prior")),
                "SM4CBC", FailStrategy.THROW);
        CryptoEngine wrong = new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("other", "v1"),
                algorithm.name(), FailStrategy.THROW);
        String value = "历史数据-🚀";
        String ciphertext = old.encrypt(value, null, null);
        assertEquals(value, current.decrypt(ciphertext));
        assertThrows(IllegalStateException.class, () -> wrong.decrypt(ciphertext));
        assertEquals(1, wrong.decryptFailures());
        assertEquals(0, current.decryptFailures());
    }

    @Test
    void splitFailurePoliciesAndCounters() {
        CryptoEngine engine = new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("test", "v1"),
                "AESGCM", FailStrategy.THROW, FailStrategy.NULL);
        assertThrows(IllegalStateException.class, () -> engine.encrypt("hello", "unknown", null));
        assertNull(engine.decrypt("ENC$1$AESGCM$v1$AQ"));
        assertNull(engine.decrypt("ENC$1$AESGCM$missing$AQ"));
        assertEquals(1, engine.encryptFailures());
        assertEquals(2, engine.decryptFailures());
        assertEquals("hello", engine.decrypt(engine.encrypt("hello", "aesgcm", null)));
    }
}

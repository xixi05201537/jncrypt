package com.aoizz.jncrypt.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class ScalarConversionTest {
    static Stream<Object> values() {
        return Stream.of(Long.MIN_VALUE, Integer.MAX_VALUE, Short.MIN_VALUE, Byte.MAX_VALUE,
                -0.25d, 3.5f, true, false, new BigDecimal("123456789.00000100"),
                new BigInteger("922337203685477580800"), "000123");
    }

    @ParameterizedTest
    @MethodSource("values")
    void preservesValueAndRuntimeType(Object value) {
        assertEquals(value, CryptoProcessor.convert(value.toString(), value.getClass()));
    }

    @Test
    void outOfRangeAndUnsupportedTargetsAreNotCoerced() {
        assertNull(CryptoProcessor.convert("128", Byte.class));
        assertNull(CryptoProcessor.convert("one", Integer.class));
        assertNull(CryptoProcessor.convert("3.14", BigInteger.class));
        assertNull(CryptoProcessor.convert("text", StringBuilder.class));
        assertEquals("001", CryptoProcessor.convert("001", CharSequence.class));
        assertEquals("001", CryptoProcessor.convert("001", Object.class));
    }
}

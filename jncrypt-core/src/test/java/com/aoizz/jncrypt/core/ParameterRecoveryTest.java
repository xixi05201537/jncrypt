package com.aoizz.jncrypt.core;

import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.crypto.BuiltinAlgorithms;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.enums.QueryMode;
import com.aoizz.jncrypt.meta.MetaResolver;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class ParameterRecoveryTest {
    static class Filter {
        @Encrypt(query = QueryMode.EQUAL) String accountNo = "abc";
        @Encrypt(algorithm = "missing", query = QueryMode.EQUAL) String broken;
        @Encrypt String ordinary = "untouched";
    }

    static class Mixed {
        @Encrypt Object value;
    }

    private CryptoProcessor processor(FailStrategy strategy) {
        MetaResolver resolver = new MetaResolver();
        return new CryptoProcessor(resolver, new ObjectGraphWalker(resolver), new CryptoEngine(
                BuiltinAlgorithms.create(), new StaticKeyProvider("test", "v1"), "SM4CBC", strategy));
    }

    @Test
    void queryFailureRestoresEarlierMapAndEntityChanges() {
        Map<String, Object> params = new LinkedHashMap<>();
        Filter filter = new Filter();
        params.put("nested", filter);
        params.put("account_no", "account");
        params.put("broken", "value");
        List<Class<?>> types = Arrays.asList(String.class, Object.class, Filter.class);
        CryptoProcessor strict = processor(FailStrategy.THROW);
        assertThrows(IllegalStateException.class, () -> strict.encryptQueryParameters(params, types, null));
        assertEquals("abc", filter.accountNo);
        assertEquals("account", params.get("account_no"));
        CryptoProcessor.Snapshot snapshot = processor(FailStrategy.RETURN_ORIGINAL).encryptQueryParameters(params, types);
        assertEquals(2, snapshot.size());
        assertEquals("value", params.get("broken"));
        assertEquals("untouched", filter.ordinary);
        assertTrue(params.get("account_no").toString().startsWith("ENC$"));
        snapshot.restore();
        assertEquals("account", params.get("account_no"));
    }

    @Test
    void mixedScalarsRoundTripAsTextAndRestoreExactReference() {
        CryptoProcessor processor = processor(FailStrategy.THROW);
        Mixed field = new Mixed();
        for (Object value : Arrays.asList(45, 'x', true, new Date(1000))) {
            field.value = value;
            CryptoProcessor.Snapshot snapshot = processor.encryptInPlace(field);
            assertEquals(1, snapshot.size());
            processor.decryptInPlace(field);
            assertEquals(value instanceof Date ? "1000" : value.toString(), field.value);
            snapshot.restore();
            assertSame(value, field.value);
        }
        field.value = new Object();
        assertTrue(processor.encryptInPlace(field).isEmpty());
        processor.decryptInPlace(field);
    }
}

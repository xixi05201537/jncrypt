package com.aoizz.jncrypt.crypto;

import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.crypto.sm4.Sm4CbcAlgorithm;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.spi.CryptoAlgorithm;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

class EngineContractTest {
    private final StaticKeyProvider keys = new StaticKeyProvider("fixture", "v1");
    private final Map<String, CryptoAlgorithm> algorithms = BuiltinAlgorithms.create();

    @Test
    void invalidConfigurationIsRejectedBeforeUse() {
        assertThrows(IllegalArgumentException.class, () -> new CryptoEngine(null, keys, null, null));
        assertThrows(IllegalArgumentException.class, () -> new CryptoEngine(Collections.emptyMap(), keys, null, null));
        assertThrows(IllegalArgumentException.class, () -> new CryptoEngine(algorithms, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new CryptoEngine(algorithms, keys, "unknown", null));
        CryptoEngine engine = new CryptoEngine(algorithms, keys, null, null);
        assertEquals("SM4CBC", engine.defaultAlgorithm());
        assertThrows(IllegalStateException.class, () -> engine.encrypt("value", "unknown", null));
        assertEquals("value", engine.decrypt(engine.encrypt("value", "", null)));
    }

    @Test
    void equalityWithoutQueryKeysFollowsPolicy() {
        StaticKeyProvider unavailable = new StaticKeyProvider("key", "v1") {
            @Override public Collection<KeyEntry> queryKeys() { return Collections.emptyList(); }
        };
        CryptoEngine engine = new CryptoEngine(algorithms, unavailable, "SM4CBC", FailStrategy.NULL);
        assertNull(engine.encryptForEquality(null, null).get(0));
        assertEquals("", engine.encryptForEquality("", null).get(0));
        String cipher = engine.encrypt("lookup", null, "EQUAL");
        assertEquals(Collections.singletonList(cipher), engine.encryptForEquality(cipher, null));
        assertNull(engine.encryptForEquality("lookup", null).get(0));
        assertEquals(1, engine.encryptFailures());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "empty", "wrong", "invalid$name"})
    void selfCheckRejectsFaultyProviderDespiteFallback(String defect) {
        CryptoAlgorithm broken = new Sm4CbcAlgorithm() {
            @Override public String name() { return defect; }
            @Override public byte[] encrypt(byte[] plain, KeyEntry key, byte[] iv) {
                if (defect.equals("missing")) return null;
                if (defect.equals("empty")) return new byte[0];
                return super.encrypt(plain, key, iv);
            }
            @Override public byte[] decrypt(byte[] cipher, KeyEntry key, byte[] iv) {
                return new byte[]{1};
            }
        };
        CryptoEngine engine = new CryptoEngine(Collections.singletonMap(defect, broken), keys,
                defect, FailStrategy.RETURN_ORIGINAL);
        assertThrows(IllegalStateException.class, engine::selfCheck);
    }

    @Test
    void concurrentRandomAndEqualityOperationsDoNotShareState() throws Exception {
        CryptoEngine engine = new CryptoEngine(algorithms, keys, "SM4CBC", FailStrategy.THROW);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CyclicBarrier start = new CyclicBarrier(8);
        String expected = engine.encrypt("shared", null, "EQUAL");
        List<Future<?>> jobs = new ArrayList<>();
        try {
            for (int worker = 0; worker < 8; worker++) {
                int id = worker;
                jobs.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    for (int round = 0; round < 40; round++) {
                        String value = id + "-订单-" + round;
                        for (String algorithm : algorithms.keySet()) {
                            assertEquals(value, engine.decrypt(engine.encrypt(value, algorithm, null)));
                        }
                        assertEquals(expected, engine.encryptForEquality("shared", null).get(0));
                    }
                    return null;
                }));
            }
            for (Future<?> job : jobs) job.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }
}

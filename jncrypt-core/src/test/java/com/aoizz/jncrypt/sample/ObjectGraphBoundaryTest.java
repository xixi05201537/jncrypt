package com.aoizz.jncrypt.sample;

import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.BuiltinAlgorithms;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ObjectGraphBoundaryTest {
    private final MetaResolver resolver = new MetaResolver();
    private final ObjectGraphWalker walker = new ObjectGraphWalker(resolver);
    private final DesensitizeProcessor masks = new DesensitizeProcessor(resolver, walker);
    private final CryptoEngine engine = new CryptoEngine(BuiltinAlgorithms.create(),
            new StaticKeyProvider("test", "v1"), "SM4CBC", FailStrategy.THROW);
    private final CryptoProcessor crypto = new CryptoProcessor(resolver, walker, engine);
    private final User user = new User("张三", "13812348000", "110101199001011234", "lookup");

    @Test
    void copiesContainersOnceWithoutChangingOriginals() {
        User[] array = {user, null, user};
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("array", array);
        root.put("set", new LinkedHashSet<>(Collections.singleton(user)));
        root.put("immutable", Collections.singleton(user));
        root.put("map", Collections.singletonMap("nested", user));
        Map<?, ?> result = (Map<?, ?>) masks.desensitize(root);
        User[] masked = (User[]) result.get("array");
        assertNotSame(array, masked);
        assertEquals("138****8000", masked[0].getMobile());
        assertNull(masked[1]);
        assertSame(masked[0], masked[2]);
        assertSame(masked[0], ((Map<?, ?>) result.get("map")).get("nested"));
        for (String key : Arrays.asList("set", "immutable")) {
            assertSame(masked[0], ((Collection<?>) result.get(key)).iterator().next());
        }
        assertEquals("13812348000", user.getMobile());
    }

    @Test
    void limitsTraversalAndKeepsUnchangedContainers() {
        Object[] root = {new User[]{user}};
        DesensitizeProcessor shallow = new DesensitizeProcessor(resolver, new ObjectGraphWalker(resolver, 1));
        assertSame(root, shallow.desensitize(root));
        assertNull(masks.desensitize(null));
        assertSame("text", masks.desensitize("text"));
        assertTrue(crypto.encryptInPlace(null).isEmpty());
        crypto.decryptInPlace(null);
        assertEquals(0, crypto.failedDecryptions());
    }

    @Test
    void arrayAndIterableReferencesShareOneSnapshot() {
        Iterable<User> rows = () -> Collections.singleton(user).iterator();
        Object[] root = {rows, new User[]{user}, null, Collections.singletonMap("user", user)};
        CryptoProcessor.Snapshot snapshot = crypto.encryptInPlace(root);
        assertEquals(2, snapshot.size());
        assertTrue(engine.isCipher(user.getIdCard()));
        assertTrue(crypto.encryptInPlace(root).isEmpty());
        snapshot.restore();
        assertEquals("lookup", user.getSearchKey());
        assertEquals("110101199001011234", user.getIdCard());
    }

    @Test
    void queryChangesOnlyEligibleParameters() {
        Map<Object, Object> params = new LinkedHashMap<>();
        params.put("searchKey", "lookup");
        params.put("idCard", "plain");
        params.put("number", 25);
        params.put(3, "other");
        params.put("empty", "");
        params.put("missing", null);
        params.put("already", engine.encrypt("existing", null, null));
        Map<Object, Object> before = new LinkedHashMap<>(params);
        assertTrue(crypto.encryptQueryParameters(null, null).isEmpty());
        assertTrue(crypto.encryptQueryParameters(params, null).isEmpty());
        CryptoProcessor.Snapshot snapshot = crypto.encryptQueryParameters(params, Collections.singleton(User.class));
        assertEquals(1, snapshot.size());
        assertEquals(engine.encrypt("lookup", null, "EQUAL"), params.get("searchKey"));
        assertEquals("plain", params.get("idCard"));
        snapshot.restore();
        assertEquals(before, params);
    }

    @Test
    void metadataCacheRespectsExclusions() {
        MetaResolver ignored = new MetaResolver(Arrays.asList(null, " ", " com.aoizz.jncrypt.sample "));
        assertNull(ignored.resolve(User.class));
        assertNull(resolver.resolve(null));
        for (Class<?> type : Arrays.asList(int.class, User[].class, Iterable.class, FailStrategy.class,
                new Object() { }.getClass(), String.class)) {
            assertTrue(resolver.shouldIgnore(type));
        }
        assertSame(resolver.resolve(User.class), resolver.resolve(User.class));
        assertTrue(resolver.cacheSize() > 0);
        resolver.clear();
        assertEquals(0, resolver.cacheSize());
    }
}

package com.baomidou.mybatisplus.core.conditions;

import com.aoizz.jncrypt.sample.User;
import com.aoizz.jncrypt.core.CryptoProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.crypto.BuiltinAlgorithms;
import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.crypto.key.StaticKeyProvider;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.mybatis.MybatisPlusWrapperSupport;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

public class WrapperCompatibilityTest {
    public static class PartialWrapper {
        public Object getSqlSegment() { return 42; }
    }

    public static class FixtureWrapper {
        Object entity;
        Object paramNameValuePairs;
        String segment;
        public String getSqlSegment() { return segment; }
    }

    @Test
    void absentOrIncompatibleApisAreIgnored() {
        for (Object input : Arrays.asList(null, "plain", new PartialWrapper(), new WrapperCompatibilityTest())) {
            assertNull(MybatisPlusWrapperSupport.entity(input));
            assertNull(MybatisPlusWrapperSupport.paramNameValuePairs(input));
            assertNull(MybatisPlusWrapperSupport.sqlSegment(input));
            assertTrue(MybatisPlusWrapperSupport.paramKeyToColumn(input).isEmpty());
        }
        FixtureWrapper wrapper = new FixtureWrapper();
        wrapper.entity = wrapper;
        wrapper.paramNameValuePairs = "wrong type";
        wrapper.segment = "";
        assertNull(MybatisPlusWrapperSupport.entity(wrapper));
        assertNull(MybatisPlusWrapperSupport.paramNameValuePairs(wrapper));
        assertTrue(MybatisPlusWrapperSupport.paramKeyToColumn(wrapper).isEmpty());
        assertNull(MybatisPlusWrapperSupport.normalize(null));
    }

    @Test
    void mapsOnlyRecognizedConditionColumns() {
        FixtureWrapper wrapper = new FixtureWrapper();
        wrapper.segment = "created > #{ew.paramNameValuePairs.time} AND t.account   in (#{ew.paramNameValuePairs.id})";
        assertEquals(Collections.singletonMap("id", "account"), MybatisPlusWrapperSupport.paramKeyToColumn(wrapper));
        wrapper.segment = " IN (#{ew.paramNameValuePairs.id})";
        assertTrue(MybatisPlusWrapperSupport.paramKeyToColumn(wrapper).isEmpty());
    }

    @Test
    void failureRestoresAllPriorReplacements() {
        FixtureWrapper wrapper = new FixtureWrapper();
        wrapper.segment = "search_key = #{ew.paramNameValuePairs.first} OR search_key = #{ew.paramNameValuePairs.second}";
        Map<String, Object> pairs = new HashMap<>();
        Map<String, Object> params = Collections.singletonMap("ew", wrapper);
        List<Class<?>> types = Collections.singletonList(User.class);
        MetaResolver resolver = new MetaResolver();
        for (FailStrategy strategy : Arrays.asList(FailStrategy.THROW, FailStrategy.RETURN_ORIGINAL)) {
            CryptoProcessor processor = new CryptoProcessor(resolver, new ObjectGraphWalker(resolver),
                    new CryptoEngine(BuiltinAlgorithms.create(), new StaticKeyProvider("test", "v1"), "SM4CBC", strategy) {
                        @Override public String encrypt(String plain, String algorithm, String mode) {
                            return super.encrypt(plain, "value".equals(plain) ? "missing" : algorithm, mode);
                        }
                    });
            wrapper.paramNameValuePairs = null;
            assertTrue(processor.encryptWrapperParams(params, types, null).isEmpty());
            wrapper.paramNameValuePairs = pairs;
            pairs.clear();
            assertTrue(processor.encryptWrapperParams(params, types, null).isEmpty());
            pairs.put("first", "lookup");
            pairs.put("second", "value");
            if (strategy == FailStrategy.THROW) {
                assertThrows(IllegalStateException.class, () -> processor.encryptWrapperParams(params, types, null));
            } else {
                CryptoProcessor.Snapshot snapshot = processor.encryptWrapperParams(params, types, null);
                assertEquals(1, snapshot.size());
                snapshot.restore();
            }
            assertEquals("lookup", pairs.get("first"));
            assertEquals("value", pairs.get("second"));
        }
    }
}

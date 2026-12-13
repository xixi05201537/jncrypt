package com.aoizz.jncrypt.meta;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.annotation.Encrypt;
import com.aoizz.jncrypt.core.DesensitizeProcessor;
import com.aoizz.jncrypt.core.ObjectGraphWalker;
import com.aoizz.jncrypt.desensitize.DesensitizeMeta;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.enums.FailStrategy;
import com.aoizz.jncrypt.spi.DesensitizeHandler;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class MetadataContractTest {
    private final MetaResolver resolver = new MetaResolver(null);
    private final ObjectGraphWalker walker = new ObjectGraphWalker(resolver);
    private final DesensitizeProcessor masks = new DesensitizeProcessor(resolver, walker);

    static class Parent {
        @Encrypt String shadowed;
        @Desensitize(rule = DesensitizeRule.MOBILE) String mobile = "13812348000";
    }

    static class Record extends Parent {
        static String type;
        final String constant = "immutable";
        String shadowed;
        int count;
        DesensitizeRule rule;
        Parent[] children;
        Map<String, Parent> index;
        Iterable<Parent> iterable;
        @Encrypt Long longId;
        @Encrypt Integer number;
        @Encrypt Short small;
        @Encrypt Byte tiny;
        @Encrypt Boolean flag;
        @Encrypt Character letter;
        @Encrypt Double amount;
        @Encrypt Float ratio;
        @Encrypt java.math.BigDecimal price;
        @Encrypt java.math.BigInteger serial;
        @Encrypt Date date;
        @Encrypt java.sql.Date day;
        @Encrypt java.sql.Timestamp timestamp;
        @Encrypt java.time.LocalDate localDate;
        @Encrypt java.time.LocalDateTime localDateTime;
        @Encrypt java.time.LocalTime localTime;
        @Encrypt Object unknown;
    }

    class Inner extends Parent { }

    @Test
    void inheritanceContainersAndScalarMetadata() {
        class Local extends Parent { }
        assertNull(resolver.resolve(Inner.class));
        assertNull(resolver.resolve(Local.class));
        assertNull(resolver.resolve(((Runnable) () -> { }).getClass()));
        EntityMeta meta = resolver.resolve(Record.class);
        assertEquals(Record.class, meta.type());
        assertTrue(meta.hasRules());
        Map<String, FieldMeta> fields = new HashMap<>();
        for (FieldMeta field : meta.fields()) {
            assertFalse(field.isImmutable());
            fields.put(field.name(), field);
        }
        assertEquals(17, fields.values().stream().filter(FieldMeta::hasEncrypt).count());
        assertFalse(fields.containsKey("shadowed"));
        assertEquals(FieldMeta.ContainerKind.ARRAY, fields.get("children").containerKind());
        assertEquals(FieldMeta.ContainerKind.MAP, fields.get("index").containerKind());
        assertTrue(fields.get("mobile").hasDesensitize());
        Record record = new Record();
        assertThrows(IllegalStateException.class, () -> fields.get("number").set(record, "bad"));
        assertEquals("138****8000", ((Record) masks.desensitize(record)).mobile);
    }

    public static class Custom implements DesensitizeHandler {
        @Override public String mask(String plain, DesensitizeMeta meta) {
            return "empty".equals(plain) ? null : plain;
        }
    }

    public static class NoDefault extends Custom {
        public NoDefault(int value) { }
    }

    static class Invalid {
        @Desensitize(handler = NoDefault.class) String test;
    }

    static class Values {
        @Desensitize(handler = Custom.class) String missing = "empty";
        @Desensitize(handler = Custom.class) String kept = "safe";
        @Desensitize(rule = DesensitizeRule.HIDE) Number number = 123;
        @Desensitize(rule = DesensitizeRule.HIDE) Boolean flag = true;
        @Desensitize(rule = DesensitizeRule.HIDE) Character letter = 'a';
        @Desensitize(rule = DesensitizeRule.HIDE) Object unsupported = new Object();
        @Desensitize(rule = DesensitizeRule.HIDE) Object text = "test";
        @Desensitize(rule = DesensitizeRule.HIDE) CharSequence sequence = "abc";
        @Desensitize(rule = DesensitizeRule.HIDE) String absent;
    }

    @Test
    void handlesTypedFieldsWithoutWritingIncompatibleStrings() {
        assertThrows(IllegalStateException.class, () -> resolver.resolve(Invalid.class));
        Values original = new Values();
        DesensitizeProcessor processor = new DesensitizeProcessor(resolver, walker, true, FailStrategy.NULL);
        Values result = (Values) processor.desensitize(original);
        assertEquals("", result.missing);
        assertEquals("safe", result.kept);
        assertNull(result.number);
        assertNull(result.flag);
        assertNull(result.letter);
        assertNull(result.unsupported);
        assertEquals("****", result.text);
        assertEquals("***", result.sequence);
        assertNull(result.absent);
        assertEquals(123, original.number);
    }
}

package com.aoizz.jncrypt.desensitize;

import com.aoizz.jncrypt.annotation.Desensitize;
import com.aoizz.jncrypt.enums.DesensitizeRule;
import com.aoizz.jncrypt.meta.FieldMeta;
import com.aoizz.jncrypt.meta.MetaResolver;
import com.aoizz.jncrypt.spi.DesensitizeHandler;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DesensitizePriorityTest {
    static class Fields {
        @Desensitize(prefixKeep = 2, suffixKeep = 1) String idCard;
        @Desensitize(rule = DesensitizeRule.MOBILE, prefixKeep = 1, maskChar = '#') String mobile;
        @Desensitize(rule = DesensitizeRule.RETAIN, suffixKeep = 2) String tail;
        @Desensitize(rule = DesensitizeRule.MOBILE, prefixKeep = 0) String zero;
        @Desensitize String hidden;
        @Desensitize(rule = DesensitizeRule.RETAIN) String legacy;
        @Desensitize(handler = CustomHandler.class, prefixKeep = 2) String custom;
    }

    public static class CustomHandler implements DesensitizeHandler {
        public String mask(String value, DesensitizeMeta meta) {
            return meta.rule() + ":" + meta.prefixKeep();
        }
    }

    private String mask(String name) {
        FieldMeta field = new MetaResolver().resolve(Fields.class).fields().stream()
                .filter(candidate -> candidate.name().equals(name)).findFirst().get();
        return field.desensitizeHandler().mask("abcdefgh", field.desensitizeMeta());
    }

    @Test
    void resolvesEffectiveRule() {
        assertEquals("ab*****h", mask("idCard"));
        assertEquals("a#######", mask("mobile"));
        assertEquals("******gh", mask("tail"));
        assertEquals("********", mask("zero"));
        assertEquals("********", mask("hidden"));
        assertEquals("abc*efgh", mask("legacy"));
        assertEquals("CUSTOM:2", mask("custom"));
    }

    static class InvalidPassword {
        @Desensitize(rule = DesensitizeRule.PASSWORD, suffixKeep = 1) String password;
    }

    static class InvalidHide {
        @Desensitize(rule = DesensitizeRule.HIDE, prefixKeep = 1) String secret;
    }

    @Test
    void rejectsPartialDisclosure() {
        MetaResolver resolver = new MetaResolver();
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(InvalidPassword.class));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(InvalidHide.class));
    }
}

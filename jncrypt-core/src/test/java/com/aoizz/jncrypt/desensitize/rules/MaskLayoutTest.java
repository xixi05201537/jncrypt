package com.aoizz.jncrypt.desensitize.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MaskLayoutTest {
    @Test
    void groupingAndOverRetention() {
        assertEquals("", Masks.grouped("", 1, 1, '*', 2, '-'));
        assertEquals("***", Masks.grouped("abc", 1, 2, '*', 2, '-'));
        assertEquals("ab-##-##-g", Masks.grouped("abcdefg", 2, 1, '#', 2, '-'));
        assertEquals("****", Masks.middle("abcd", -1, -1, '*'));
        assertEquals("###", Masks.all(3, '#'));
    }
}

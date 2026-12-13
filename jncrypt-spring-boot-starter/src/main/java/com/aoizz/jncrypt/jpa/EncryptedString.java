package com.aoizz.jncrypt.jpa;

import com.aoizz.jncrypt.crypto.CryptoEngine;

public abstract class EncryptedString {
    private final CryptoEngine engine;
    private final String queryMode;

    protected EncryptedString(CryptoEngine engine, boolean searchable) {
        this.engine = engine;
        this.queryMode = searchable ? "EQUAL" : null;
    }

    public String convertToDatabaseColumn(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String encrypted = engine.encrypt(value, null, queryMode);
        if (!engine.isCipher(encrypted)) {
            throw new IllegalStateException("JPA 字段未成功加密，拒绝写入");
        }
        return encrypted;
    }

    public String convertToEntityAttribute(String value) {
        return engine.decrypt(value);
    }
}

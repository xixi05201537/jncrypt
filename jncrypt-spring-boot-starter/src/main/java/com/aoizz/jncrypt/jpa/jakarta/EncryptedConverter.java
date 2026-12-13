package com.aoizz.jncrypt.jpa.jakarta;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.jpa.EncryptedString;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class EncryptedConverter extends EncryptedString implements AttributeConverter<String, String> {
    public EncryptedConverter(CryptoEngine engine) {
        super(engine, false);
    }
}

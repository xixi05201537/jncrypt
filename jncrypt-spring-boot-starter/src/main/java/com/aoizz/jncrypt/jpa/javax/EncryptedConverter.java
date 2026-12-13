package com.aoizz.jncrypt.jpa.javax;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.jpa.EncryptedString;
import javax.persistence.AttributeConverter;
import javax.persistence.Converter;

@Converter
public class EncryptedConverter extends EncryptedString implements AttributeConverter<String, String> {
    public EncryptedConverter(CryptoEngine engine) {
        super(engine, false);
    }
}

package com.aoizz.jncrypt.jpa.jakarta;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.jpa.EncryptedString;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
public class SearchableConverter extends EncryptedString implements AttributeConverter<String, String> {
    public SearchableConverter(CryptoEngine engine) {
        super(engine, true);
    }
}

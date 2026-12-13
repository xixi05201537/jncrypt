package com.aoizz.jncrypt.jpa.javax;

import com.aoizz.jncrypt.crypto.CryptoEngine;
import com.aoizz.jncrypt.jpa.EncryptedString;
import javax.persistence.AttributeConverter;
import javax.persistence.Converter;

@Converter
public class SearchableConverter extends EncryptedString implements AttributeConverter<String, String> {
    public SearchableConverter(CryptoEngine engine) {
        super(engine, true);
    }
}

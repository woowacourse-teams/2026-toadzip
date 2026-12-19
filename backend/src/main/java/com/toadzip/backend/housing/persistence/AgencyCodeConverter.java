package com.toadzip.backend.housing.persistence;

import com.toadzip.backend.global.persistence.LegacyEnumAttributeConverter;
import com.toadzip.backend.housing.domain.AgencyCode;
import jakarta.persistence.Converter;

@Converter
public class AgencyCodeConverter extends LegacyEnumAttributeConverter<AgencyCode> {

    @Override
    protected AgencyCode fromStoredValue(String databaseValue) {
        return AgencyCode.fromStoredValue(databaseValue);
    }
}

package com.toadzip.backend.housing.service;

import com.toadzip.backend.housing.domain.HousingComplex;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class HousingComplexSourceIdentifierGenerator {

    public String generate() {
        return HousingComplex.ADMIN_SOURCE_PREFIX + UUID.randomUUID();
    }

    public String generateForAnnouncement() {
        return HousingComplex.ANNOUNCEMENT_SOURCE_PREFIX + UUID.randomUUID();
    }
}

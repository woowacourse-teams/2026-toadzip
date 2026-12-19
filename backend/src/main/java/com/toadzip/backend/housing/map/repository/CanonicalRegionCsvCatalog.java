package com.toadzip.backend.housing.map.repository;

import java.util.Set;

record CanonicalRegionCsvCatalog(String effectiveDate, Set<String> regionCodes) {
}

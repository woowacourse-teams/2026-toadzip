package com.toadzip.backend.housing.repository;

import java.util.Map;

public record HousingComplexFilterPredicate(String sql, Map<String, Object> parameters) {

    public HousingComplexFilterPredicate {
        parameters = Map.copyOf(parameters);
    }
}

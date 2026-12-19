package com.toadzip.backend.housing.map.repository;

import java.util.Map;

record MapClusteringAggregateSqlQuery(String sql, Map<String, Object> parameters) {

    MapClusteringAggregateSqlQuery {
        parameters = Map.copyOf(parameters);
    }
}

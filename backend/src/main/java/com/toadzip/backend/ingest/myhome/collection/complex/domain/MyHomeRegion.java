package com.toadzip.backend.ingest.myhome.collection.complex.domain;

public record MyHomeRegion(String provinceCode, String districtCode, String provinceName, String districtName) {

    public String description() {
        return provinceName + " " + districtName;
    }
}

package com.toadzip.backend.housing.floorplan.domain;

/** 평면도를 어디에서 얻었는지. 기관이 공고에 올린 것과 공공데이터로 따로 공개한 것이 있다. */
public enum FloorPlanSourceKind {
    ANNOUNCEMENT,
    OPEN_DATA
}

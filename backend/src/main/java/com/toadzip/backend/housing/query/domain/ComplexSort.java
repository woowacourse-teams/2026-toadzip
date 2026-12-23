package com.toadzip.backend.housing.query.domain;

public enum ComplexSort {
    /** 모집 중(접수중·공고중)인 단지를 먼저, 그 안에서는 최근 공고순. */
    RECRUITING_FIRST,
    LATEST_ANNOUNCEMENT,
    DEPOSIT_ASC,
    MONTHLY_RENT_ASC,
    AREA_DESC,
    COMPLETION_DATE_DESC
}

package com.toadzip.backend.housing.maintenance.domain;

/** 한 세대가 한 달에 평균으로 낸 개별사용료(원). 단지에 따로 부과된 금액이 없는 항목은 null이다. */
public record AverageUsageFee(long total, Long electricity, Long water, Long heating) {
}

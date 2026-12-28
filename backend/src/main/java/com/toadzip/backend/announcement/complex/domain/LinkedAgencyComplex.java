package com.toadzip.backend.announcement.complex.domain;

/** 기관 공고의 단지와 거기에 이어진 제품 단지. */
public record LinkedAgencyComplex(
        String announcementKey, String sourceComplexName, String address, long housingComplexId
) {
}

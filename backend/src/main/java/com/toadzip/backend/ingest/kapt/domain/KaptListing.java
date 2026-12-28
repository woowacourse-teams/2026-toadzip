package com.toadzip.backend.ingest.kapt.domain;

/** 공동주택 단지 목록의 한 행. */
public record KaptListing(String kaptCode, String name, String legalDongCode) {
}

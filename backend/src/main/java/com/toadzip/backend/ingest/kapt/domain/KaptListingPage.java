package com.toadzip.backend.ingest.kapt.domain;

import java.util.List;

/** 공동주택 단지 목록의 한 페이지. */
public record KaptListingPage(int totalCount, List<KaptListing> listings) {

    public KaptListingPage {
        listings = List.copyOf(listings);
    }
}

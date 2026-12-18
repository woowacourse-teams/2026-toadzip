package com.toadzip.backend.ingest.gh.translation;

/** GH 공고가 알려 준 지구. 준비 단지 힌트이고, 소재지(지번)를 못 읽었으면 null이다. */
public record GhDistrict(String name, String address) {
}

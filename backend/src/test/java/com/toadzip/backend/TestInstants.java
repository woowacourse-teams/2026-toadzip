package com.toadzip.backend;

import java.time.Instant;

/** 관리자 수정 시각처럼 호출자가 넘기는 시각을 고정해 검증할 때 쓰는 마이크로초 정밀도 시각이다. */
public final class TestInstants {

    public static final Instant FIXED_NOW = Instant.parse("2026-12-01T03:04:05.123456Z");

    private TestInstants() {
    }
}

package com.toadzip.backend.ingest.refinement.domain;

/** 기관 원천 하나를 정제한 결과. 기관 공통이다. */
public enum RefinementOutcome {
    CREATED,
    /** 이어받은 공고의 값이 원천으로 바뀌었거나 정정공고를 원공고에 이었다. */
    UPDATED,
    UNCHANGED,
    /** 사람이 정한 공고라 원천 값을 덮지 않고 원천 확인으로 넘겼다. */
    REVIEW_REQUIRED,
    /** 그 원천을 따르는 공고가 모두 휴지통이라 건너뛰었다. */
    TRASHED,
    /** 새 공고를 만들 공고명·게시일·원문 URL이 원천에 아직 없어 만들지 않았다. */
    VALUES_MISSING,
    /** 공고에 딸린 원천(LH 상세)을 아직 받지 못해 정제하지 않았다. */
    SOURCES_MISSING,
    /** 공고 값으로 옮길 수 없는 원천(공급유형을 정할 수 없거나 주택목록 없이 새로 올라온 매입임대 LH 공고)이라 정제하지 않았다. */
    UNTRANSLATABLE;

    /** 공고를 만들거나 고치지 않고 보류했는지. 실패가 아니라 원천이 채워지면 다음 정제에서 풀린다. */
    public boolean isHeld() {
        return this == VALUES_MISSING || this == SOURCES_MISSING || this == UNTRANSLATABLE;
    }

    /** 원천이 아직 다 오지 않아 공고를 만들지 못했으면, 다시 받으면 달라질 수 있다. */
    public boolean waitsForSources() {
        return this == VALUES_MISSING || this == SOURCES_MISSING;
    }
}

package com.toadzip.backend.ingest.pipeline.domain;

import java.util.EnumSet;
import java.util.Set;

public enum DataPipelineStep {
    // 지원을 종료한 단계도 지난 실행 이력을 읽도록 값을 남긴다. 어느 단계가 종료됐는지는 RETIRED 목록이 정한다.
    COLLECT_SH_ANNOUNCEMENTS("SH 공고 원천 수집", Kind.COLLECTION),
    COLLECT_GH_ANNOUNCEMENTS("GH 공고 원천 수집", Kind.COLLECTION),
    COLLECT_MYHOME_COMPLEXES("마이홈 단지 수집", Kind.COLLECTION),
    COLLECT_LH_LEASE_CATALOG("LH 임대 카탈로그 수집", Kind.COLLECTION),
    MAP_MYHOME_COMPLEXES("마이홈 단지 정제", Kind.REFINEMENT),
    REGISTER_MYHOME_COMPLEXES("준비된 신규 단지 등록", Kind.REFINEMENT),
    ENRICH_LH_HOUSING_TYPE_HOUSEHOLDS("LH 주택형 세대수 보강", Kind.REFINEMENT),
    COLLECT_MYHOME_ANNOUNCEMENTS("마이홈 공고 수집", Kind.COLLECTION),
    COLLECT_LH_ANNOUNCEMENT_CATALOG("LH 공고 목록 수집", Kind.LH_ANNOUNCEMENT_COLLECTION),
    COLLECT_LH_ANNOUNCEMENT_SUPPLIES("LH 공고 공급 원본 수집", Kind.LH_ANNOUNCEMENT_COLLECTION),
    COLLECT_LH_ANNOUNCEMENT_DETAILS("LH 공고 상세 원본 수집", Kind.LH_ANNOUNCEMENT_COLLECTION),
    MAP_MYHOME_ANNOUNCEMENTS("마이홈 공고 정제", Kind.REFINEMENT),
    ENRICH_LH_ANNOUNCEMENTS("LH 공고 상세·공급 정보 보강", Kind.REFINEMENT),
    MAP_SH_ANNOUNCEMENTS("SH 공고 정제", Kind.REFINEMENT),
    MAP_GH_ANNOUNCEMENTS("GH 공고 정제", Kind.REFINEMENT),
    MAP_LH_ANNOUNCEMENTS("LH 공고 정제", Kind.REFINEMENT),
    COLLECT_REFINE_SH_ANNOUNCEMENTS("SH 공고 수집·정제", Kind.COLLECTION, true),
    COLLECT_REFINE_GH_ANNOUNCEMENTS("GH 공고 수집·정제", Kind.COLLECTION, true),
    COLLECT_REFINE_LH_ANNOUNCEMENTS("LH 공고 수집·정제", Kind.LH_ANNOUNCEMENT_COLLECTION, true),
    COLLECT_REFINE_FLOOR_PLANS("평면도 수집·정제", Kind.COLLECTION, true),
    COLLECT_RECRUITMENT_RESULTS("지난 모집 결과 수집", Kind.COLLECTION, true),
    COLLECT_REFINE_MAINTENANCE_FEES("관리비 수집·정제", Kind.COLLECTION, true);

    /** 지원을 종료해 실행하지 않는 단계. 지난 실행 이력을 읽도록 값만 남긴다. */
    private static final Set<DataPipelineStep> RETIRED = EnumSet.of(
            COLLECT_MYHOME_COMPLEXES, MAP_MYHOME_COMPLEXES, REGISTER_MYHOME_COMPLEXES,
            COLLECT_MYHOME_ANNOUNCEMENTS, COLLECT_LH_ANNOUNCEMENT_SUPPLIES, MAP_MYHOME_ANNOUNCEMENTS,
            ENRICH_LH_ANNOUNCEMENTS,
            COLLECT_SH_ANNOUNCEMENTS, MAP_SH_ANNOUNCEMENTS, COLLECT_GH_ANNOUNCEMENTS, MAP_GH_ANNOUNCEMENTS
    );

    private final String displayName;
    private final Kind kind;
    private final boolean refinesWhileCollecting;

    DataPipelineStep(String displayName, Kind kind) {
        this(displayName, kind, false);
    }

    DataPipelineStep(String displayName, Kind kind, boolean refinesWhileCollecting) {
        this.displayName = displayName;
        this.kind = kind;
        this.refinesWhileCollecting = refinesWhileCollecting;
    }

    public boolean isRetired() {
        return RETIRED.contains(this);
    }

    public boolean isCollection() {
        return kind != Kind.REFINEMENT;
    }

    /** LH 공고 API를 함께 쓰는 수집 단계라서, 한 단계가 호출 제한에 걸리면 뒤 단계도 건너뛴다. */
    public boolean isLhAnnouncementCollection() {
        return kind == Kind.LH_ANNOUNCEMENT_COLLECTION;
    }

    /** 수집한 묶음(게시판 한 페이지, LH 요청 묶음)을 받을 때마다 바로 정제하는 단계다. 호출 제한에 걸려도 처리한 묶음은 정제돼 있다. */
    public boolean isCollectionAndRefinement() {
        return refinesWhileCollecting;
    }

    public String displayName() {
        return displayName;
    }

    private enum Kind {
        COLLECTION,
        LH_ANNOUNCEMENT_COLLECTION,
        REFINEMENT
    }
}

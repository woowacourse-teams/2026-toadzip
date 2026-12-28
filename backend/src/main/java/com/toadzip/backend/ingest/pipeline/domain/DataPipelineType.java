package com.toadzip.backend.ingest.pipeline.domain;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.exception.InvalidIngestRequestException;
import com.toadzip.backend.ingest.exception.RetiredIngestOperationException;
import com.toadzip.backend.ingest.exception.RetiredIngestOperationException.Retirement;
import java.util.Arrays;
import java.util.List;

/**
 * 관리자가 시작하거나 스스로 시작하는 수집·정제 실행의 종류. 게시판 기관의 공고 수집·정제는 기관마다 유형 하나와 단계 하나를 두므로, 기관을
 * 더할 때 상수 한 줄만 더한다.
 */
public enum DataPipelineType {
    COMPLEX_COLLECTION("complex-collection", Domain.COMPLEX, true, false, Retirement.MYHOME_COMPLEX, List.of(
            DataPipelineStep.COLLECT_MYHOME_COMPLEXES, DataPipelineStep.COLLECT_LH_LEASE_CATALOG)),
    COMPLEX_REGISTRATION("complex-registration", Domain.COMPLEX, false, false, Retirement.MYHOME_COMPLEX, List.of(
            DataPipelineStep.REGISTER_MYHOME_COMPLEXES)),
    COMPLEX_REFINEMENT("complex-refinement", Domain.COMPLEX, false, false, Retirement.COMPLEX_REFINEMENT, List.of(
            DataPipelineStep.MAP_MYHOME_COMPLEXES, DataPipelineStep.ENRICH_LH_HOUSING_TYPE_HOUSEHOLDS)),
    ANNOUNCEMENT_COLLECTION("announcement-collection", Domain.ANNOUNCEMENT, true, false, null, AgencyCode.LH, false,
            List.of(DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG,
                    DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_DETAILS)),
    ANNOUNCEMENT_REFINEMENT("announcement-refinement", Domain.ANNOUNCEMENT, false, false, null, List.of(
            DataPipelineStep.MAP_LH_ANNOUNCEMENTS)),
    COMPLEX_SYNC("complex-sync", Domain.COMPLEX, true, true, Retirement.COMPLEX_REFINEMENT, List.of(
            DataPipelineStep.COLLECT_MYHOME_COMPLEXES, DataPipelineStep.COLLECT_LH_LEASE_CATALOG,
            DataPipelineStep.MAP_MYHOME_COMPLEXES, DataPipelineStep.ENRICH_LH_HOUSING_TYPE_HOUSEHOLDS)),
    ANNOUNCEMENT_SYNC("announcement-sync", Domain.ANNOUNCEMENT, true, true, null, AgencyCode.LH, true, List.of(
            DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_CATALOG, DataPipelineStep.COLLECT_REFINE_LH_ANNOUNCEMENTS)),
    ANNOUNCEMENT_REGISTRATION("announcement-registration", Domain.ANNOUNCEMENT, false, true,
            Retirement.MYHOME_ANNOUNCEMENT_REFINEMENT, AgencyCode.LH, false, List.of(
            DataPipelineStep.COLLECT_MYHOME_ANNOUNCEMENTS, DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_SUPPLIES,
            DataPipelineStep.COLLECT_LH_ANNOUNCEMENT_DETAILS, DataPipelineStep.MAP_MYHOME_ANNOUNCEMENTS)),
    SH_ANNOUNCEMENT_COLLECTION("sh-announcement-collection", AgencyCode.SH,
            DataPipelineStep.COLLECT_REFINE_SH_ANNOUNCEMENTS),
    GH_ANNOUNCEMENT_COLLECTION("gh-announcement-collection", AgencyCode.GH,
            DataPipelineStep.COLLECT_REFINE_GH_ANNOUNCEMENTS),
    /** 공고 수집과 따로 돌아, 기관 웹페이지를 읽지 못해도 공고 수집의 성공 기록이 멈추지 않는다. */
    FLOOR_PLAN_COLLECTION("floor-plan-collection", Domain.ANNOUNCEMENT, false, false, null, null, true, List.of(
            DataPipelineStep.COLLECT_REFINE_FLOOR_PLANS)),
    /** 기관이 매달 새로 올리는 지난 모집 결과. 새 자료가 없으면 확인만 하고 끝난다. */
    RECRUITMENT_RESULT_COLLECTION("recruitment-result-collection", Domain.ANNOUNCEMENT, false, false, null, null, true,
            List.of(DataPipelineStep.COLLECT_RECRUITMENT_RESULTS)),
    /** K-apt가 매달 공개하는 단지 관리비. 하루 호출 제한 안에서 실행마다 몇십 단지씩 나눠 받는다. */
    MAINTENANCE_FEE_COLLECTION("maintenance-fee-collection", Domain.ANNOUNCEMENT, true, false, null, null, true,
            List.of(DataPipelineStep.COLLECT_REFINE_MAINTENANCE_FEES));

    private final String pathValue;
    private final Domain domain;
    private final boolean requiresServiceKey;
    private final boolean chainsCollectionToRefinement;
    private final Retirement retirement;
    private final AgencyCode collectedAgency;
    private final boolean autoCollected;
    private final List<DataPipelineStep> steps;

    /** 게시판 기관의 공고 수집·정제. 공공데이터포털 키 없이 한 단계로 수집하면서 정제하고, 정해진 간격으로 스스로 시작한다. */
    DataPipelineType(String pathValue, AgencyCode boardAgency, DataPipelineStep collectionAndRefinement) {
        this(pathValue, Domain.ANNOUNCEMENT, false, false, null, boardAgency, true,
                List.of(collectionAndRefinement));
    }

    /** 기관 공고를 수집하지 않는 유형. */
    DataPipelineType(String pathValue, Domain domain, boolean requiresServiceKey,
            boolean chainsCollectionToRefinement, Retirement retirement, List<DataPipelineStep> steps) {
        this(pathValue, domain, requiresServiceKey, chainsCollectionToRefinement, retirement, null, false, steps);
    }

    /**
     * @param requiresServiceKey 공공데이터포털 API를 호출해 서버의 수집 키가 있어야 시작할 수 있다.
     * @param chainsCollectionToRefinement 한 실행에서 수집 뒤 정제까지 이어 가서, 정제 단계가 앞선 수집의 성공을 요구한다.
     * @param retirement 지원을 종료한 유형의 안내 종류. 실행할 수 있는 유형은 null이다.
     *                   지난 실행 이력을 읽도록 종료한 유형과 단계 정의도 남긴다.
     * @param collectedAgency 이 유형이 공고를 수집하는 기관. 운영 현황이 기관별 최근 수집을 볼 때 쓴다. 없으면 null이다.
     * @param autoCollected 정해진 간격으로 스스로 시작하는 유형인지.
     */
    DataPipelineType(
            String pathValue,
            Domain domain,
            boolean requiresServiceKey,
            boolean chainsCollectionToRefinement,
            Retirement retirement,
            AgencyCode collectedAgency,
            boolean autoCollected,
            List<DataPipelineStep> steps
    ) {
        this.pathValue = pathValue;
        this.domain = domain;
        this.requiresServiceKey = requiresServiceKey;
        this.chainsCollectionToRefinement = chainsCollectionToRefinement;
        this.retirement = retirement;
        this.collectedAgency = collectedAgency;
        this.autoCollected = autoCollected;
        this.steps = steps;
    }

    public static DataPipelineType fromPathValue(String pathValue) {
        return Arrays.stream(values())
                .filter(type -> type.pathValue.equals(pathValue))
                .findFirst()
                .orElseThrow(() -> new InvalidIngestRequestException(
                        "지원하지 않는 데이터 수집·정제 작업입니다."
                ));
    }

    public List<DataPipelineStep> steps() {
        return steps;
    }

    /** 그 기관의 공고를 수집하는 유형. 선언 순서다. */
    public static List<DataPipelineType> collecting(AgencyCode agency) {
        return Arrays.stream(values()).filter(type -> type.collectedAgency == agency).toList();
    }

    /** 정해진 간격으로 스스로 시작하는 유형. 선언 순서다. */
    public static List<DataPipelineType> autoCollected() {
        return Arrays.stream(values()).filter(type -> type.autoCollected).toList();
    }

    public static List<DataPipelineType> ofDomain(Domain domain) {
        return Arrays.stream(values())
                .filter(type -> type.domain == domain)
                .toList();
    }

    public void rejectIfRetired() {
        if (retirement != null) {
            throw RetiredIngestOperationException.of(retirement);
        }
    }

    public boolean requiresServiceKey() {
        return requiresServiceKey;
    }

    public boolean requiresSuccessfulCollection(DataPipelineStep step) {
        return chainsCollectionToRefinement && !step.isCollection();
    }

    public int sequenceOf(DataPipelineStep step) {
        int index = steps().indexOf(step);
        if (index < 0) {
            throw new IllegalArgumentException("파이프라인 유형에 속하지 않는 단계입니다.");
        }
        return index + 1;
    }

    /** 실행 이력을 나눠 보는 구분. SH·GH 공고 수집도 공고 수집 화면에서 실행하므로 공고 이력에 넣는다. */
    public enum Domain {
        COMPLEX,
        ANNOUNCEMENT
    }
}

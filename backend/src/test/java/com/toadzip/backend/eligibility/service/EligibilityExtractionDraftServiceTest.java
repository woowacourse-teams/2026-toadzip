package com.toadzip.backend.eligibility.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.Group;
import com.toadzip.backend.eligibility.domain.ExtractedEligibility.UnknownKind;
import com.toadzip.backend.region.repository.RegionSearchResult;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

class EligibilityExtractionDraftServiceTest {
    private static final List<RegionSearchResult> CATALOG = List.of(
            new RegionSearchResult("11140", "서울특별시", "중구", "서울특별시 중구"),
            new RegionSearchResult("26110", "부산광역시", "중구", "부산광역시 중구"),
            new RegionSearchResult("28237", "인천광역시", "서해구", "인천광역시 서해구"),
            new RegionSearchResult("41461", "경기도", "용인시 처인구", "경기도 용인시 처인구"),
            new RegionSearchResult("41463", "경기도", "용인시 기흥구", "경기도 용인시 기흥구"),
            new RegionSearchResult("44150", "충청남도", "공주시", "충청남도 공주시"),
            new RegionSearchResult("4415010100", "충청남도", "공주시", "충청남도 공주시 반죽동"));
    private static final ExtractedEligibility UNKNOWN_KINDS = new ExtractedEligibility(
            new Group("eligibility.common", List.of(), List.of()), List.of(), List.of(), Map.of(), List.of(
                    new UnknownKind("PET_OWNER", "eligibility.common.requirements[1]"),
                    new UnknownKind("VETERAN", "eligibility.common.requirements[0].adjustments[1]")));

    private final Logger logger = (Logger) LoggerFactory.getLogger(EligibilityExtractionDraftService.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final TransactionTemplate transaction = new TransactionTemplate(new NothingToStore());

    @BeforeEach
    void attach() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void detach() {
        logger.detachAppender(logs);
    }

    @Test
    void 공고의_지역_이름은_시도_시군구_코드로_바꾸고_어느_곳인지_모를_이름은_비운다() {
        assertThat(EligibilityExtractionDraftService.regionCodes(CATALOG, "인천광역시")).containsExactly("28");
        assertThat(EligibilityExtractionDraftService.regionCodes(CATALOG, "경기도 용인시")).containsExactly("41461", "41463");
        // 읍·면·동 코드는 넣지 않는다.
        assertThat(EligibilityExtractionDraftService.regionCodes(CATALOG, "공주시")).containsExactly("44150");
        // 시·도 없이 쓴 중구는 서울·부산 어느 곳인지 알 수 없어 직접 확인으로 둔다.
        assertThat(EligibilityExtractionDraftService.regionCodes(CATALOG, "중구")).isEmpty();
        assertThat(EligibilityExtractionDraftService.regionCodes(CATALOG, "서울특별시 중구")).containsExactly("11140");
    }

    @Test
    void 공고문이_줄여_적은_시도_이름도_시도_코드로_바꾼다() {
        // LH 든든전세의 모집권역은 '부산·울산·경남'처럼 적힌다. 바꾸지 못하면 거주 요건을 판정하지 않아 전국 누구나 지원 가능이 된다.
        List<RegionSearchResult> catalog = List.of(
                new RegionSearchResult("26110", "부산광역시", "중구", "부산광역시 중구"),
                new RegionSearchResult("48121", "경상남도", "창원시 의창구", "경상남도 창원시 의창구"),
                new RegionSearchResult("12210", "전남광주통합특별시", "동구", "전남광주통합특별시 동구"),
                new RegionSearchResult("41610", "경기도", "광주시", "경기도 광주시"));

        assertThat(EligibilityExtractionDraftService.regionCodes(catalog, "부산")).containsExactly("26");
        assertThat(EligibilityExtractionDraftService.regionCodes(catalog, "경남")).containsExactly("48");
        assertThat(EligibilityExtractionDraftService.regionCodes(catalog, "전라남도")).containsExactly("12");
        assertThat(EligibilityExtractionDraftService.regionCodes(catalog, "광주")).containsExactly("12");
        assertThat(EligibilityExtractionDraftService.regionCodes(catalog, "광주시")).containsExactly("41610");
        assertThat(EligibilityExtractionDraftService.regionCodes(catalog, "해당 지역")).isEmpty();
    }

    @Test
    void 계약에_없는_종류는_저장이_커밋된_뒤에_종류마다_한_줄_기록한다() {
        transaction.executeWithoutResult(status -> {
            EligibilityExtractionDraftService.warnUnknownKinds(7L, UNKNOWN_KINDS);
            assertThat(logs.list).isEmpty();
        });

        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage).containsExactly(
                "event=eligibility.extraction.unknown_kind announcementId=7 kind=PET_OWNER"
                        + " path=eligibility.common.requirements[1]",
                "event=eligibility.extraction.unknown_kind announcementId=7 kind=VETERAN"
                        + " path=eligibility.common.requirements[0].adjustments[1]");
    }

    @Test
    void 저장이_되돌려지면_계약에_없는_종류를_기록하지_않는다() {
        transaction.executeWithoutResult(status -> {
            EligibilityExtractionDraftService.warnUnknownKinds(7L, UNKNOWN_KINDS);
            status.setRollbackOnly();
        });

        assertThat(logs.list).isEmpty();
    }

    @Test
    void 기록하는_종류_이름은_제어_문자를_지우고_길이를_줄인다() {
        String logged = EligibilityExtractionDraftService.loggable("A\nforged line " + "x".repeat(200));

        assertThat(logged).startsWith("A forged line").doesNotContain("\n").hasSize(64);
        // 유니코드 줄 구분자(NEL, LS, PS)도 로그 한 줄을 가르지 못한다.
        assertThat(EligibilityExtractionDraftService.loggable("A\u0085B\u2028C\u2029D\r\nE")).isEqualTo("A B C D  E");
        assertThat(EligibilityExtractionDraftService.loggable("PET_OWNER")).isEqualTo("PET_OWNER");
    }

    /** 저장소 없이 커밋·되돌리기 시점만 만드는 트랜잭션 관리자. */
    private static class NothingToStore extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {}

        @Override
        protected void doCommit(DefaultTransactionStatus status) {}

        @Override
        protected void doRollback(DefaultTransactionStatus status) {}
    }
}

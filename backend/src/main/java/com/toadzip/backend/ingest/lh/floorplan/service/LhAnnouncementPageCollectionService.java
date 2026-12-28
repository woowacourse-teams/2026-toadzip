package com.toadzip.backend.ingest.lh.floorplan.service;

import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.collection.board.service.BoardRequests;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.collection.service.ExternalDataCallFailureException;
import com.toadzip.backend.ingest.collection.service.ExternalDataRetryExecutor;
import com.toadzip.backend.ingest.failure.service.ExternalDataFailureRecorder;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.repository.LhAnnouncementCatalogSourceReader;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhAnnouncementPage;
import com.toadzip.backend.ingest.lh.floorplan.domain.LhPageComplex;
import com.toadzip.backend.ingest.lh.floorplan.repository.LhAnnouncementPageClient;
import com.toadzip.backend.ingest.lh.floorplan.repository.LhAnnouncementPageParser;
import com.toadzip.backend.ingest.lh.floorplan.repository.LhAnnouncementPageStore;
import com.toadzip.backend.ingest.lh.translation.LhRentalTypes;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

/**
 * LH 공고 목록에 있는 건설임대 공고의 웹페이지를 받아 평면도 원천을 저장한다. 아직 안 받았거나 목록 행이 바뀐 공고를 최근 공고부터
 * 실행마다 정한 수만큼 받는다. 지난 공고의 평면도도 단지에 쓰이므로 접수가 끝난 공고도 받는다. 관리자가 직접 시작하면 읽지 못한
 * 공고도 모두 다시 받는다. 파서를 고쳐 배포한 뒤 다시 받는 방법이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@EnableConfigurationProperties(LhFloorPlanProperties.class)
public class LhAnnouncementPageCollectionService {

    /** 이만큼 이어서 읽지 못하면 페이지 형식이 바뀌었거나 점검 화면이라고 보고 남은 공고를 받지 않는다. */
    private static final int MAX_CONSECUTIVE_UNREADABLE = 5;
    private static final Comparator<LhAnnouncementCatalogSourceView> LATEST_FIRST = Comparator.comparing(
            (LhAnnouncementCatalogSourceView source) -> source.noticeLocalDate().orElse(LocalDate.MIN)).reversed();

    private final LhAnnouncementCatalogSourceReader catalog;
    private final LhAnnouncementPageClient client;
    private final LhAnnouncementPageParser parser;
    private final LhAnnouncementPageStore store;
    private final ExternalDataRetryExecutor retryExecutor;
    private final ExternalDataFailureRecorder failures;
    private final LhFloorPlanProperties properties;
    private final Clock clock;

    public ExternalDataCollectionReport collect() {
        IngestExecutionScope.requireHeld();
        List<LhAnnouncementCatalogSourceView> targets = targets();
        BoardRequests requests = new BoardRequests(ExternalDataSource.LH_ANNOUNCEMENT_PAGE, retryExecutor,
                properties.requestInterval());
        IngestExecutionScope.beginWork("LH 공고 페이지 평면도 수집", "공고", targets.size());
        List<Outcome> outcomes = new ArrayList<>();
        for (LhAnnouncementCatalogSourceView target : targets) {
            if (requests.halted() || isPageFormatBroken(outcomes)) {
                break;
            }
            outcomes.add(collect(target, requests));
            IngestExecutionScope.workCompleted();
        }
        int stored = Collections.frequency(outcomes, Outcome.STORED);
        return new ExternalDataCollectionReport(ExternalDataSource.LH_ANNOUNCEMENT_PAGE.operation(), stored,
                outcomes.size() - stored, requests.callCount(), targets.size() - outcomes.size(),
                requests.rateLimitedCount(), stored);
    }

    private static boolean isPageFormatBroken(List<Outcome> outcomes) {
        if (outcomes.size() < MAX_CONSECUTIVE_UNREADABLE) {
            return false;
        }
        return outcomes.subList(outcomes.size() - MAX_CONSECUTIVE_UNREADABLE, outcomes.size()).stream()
                .allMatch(outcome -> outcome == Outcome.UNREADABLE);
    }

    private List<LhAnnouncementCatalogSourceView> targets() {
        Map<String, LhAnnouncementPage> pages = store.findAllByPanId();
        Instant now = clock.instant();
        boolean retriesUnreadable = !IngestExecutionScope.isIncrementalCollection();
        return catalog.findAllPresentRentalHousingAnnouncements().stream()
                .filter(LhAnnouncementPageCollectionService::isConstructedRental)
                .filter(source -> {
                    LhAnnouncementPage page = pages.get(source.getPanId());
                    return page == null || page.needsCollection(source.getChangedAt(), now)
                            || (retriesUnreadable && page.isUnreadable());
                })
                .sorted(Comparator.comparing((LhAnnouncementCatalogSourceView source) ->
                        unreadableSince(pages.get(source.getPanId()))).thenComparing(LATEST_FIRST))
                .limit(properties.pagesPerRun()).toList();
    }

    /**
     * 읽지 못한 공고는 다른 공고 뒤에서 오래전에 시도한 것부터 받는다. 늘 읽지 못하는 공고가 앞에 이어져 있으면 실행할 때마다 거기서
     * 멈춰 뒤의 공고에 닿지 못한다.
     */
    private static Instant unreadableSince(LhAnnouncementPage page) {
        if (page == null || !page.isUnreadable()) {
            return Instant.MIN;
        }
        return page.getAttemptedAt();
    }

    /** 매입임대는 기존 주택을 사들인 것이라 공고에 평면도를 올리지 않는다. */
    private static boolean isConstructedRental(LhAnnouncementCatalogSourceView source) {
        return LhRentalTypes.productType(source.getAnnouncementTypeCode(), source.getSupplyInfoTypeCode())
                .filter(type -> type != RentalType.PURCHASED_RENTAL).isPresent();
    }

    private Outcome collect(LhAnnouncementCatalogSourceView target, BoardRequests requests) {
        String request = "PAN_ID=" + target.getPanId();
        List<LhPageComplex> complexes;
        try {
            complexes = parser.parse(requests.send(request, () -> client.fetch(target.getDetailUrl())));
        }
        catch (ExternalDataCallFailureException | ExternalDataRequestException exception) {
            failures.record(ExternalDataSource.LH_ANNOUNCEMENT_PAGE, request, exception, log,
                    "LH 공고 페이지의 평면도를 받지 못했습니다");
            if (isUnreachable(exception)) {
                return Outcome.UNREACHABLE;
            }
            store.saveUnreadable(target.getPanId(), target.getChangedAt());
            return Outcome.UNREADABLE;
        }
        store.saveCollected(target.getPanId(), target.getChangedAt(), complexes);
        failures.resolve(ExternalDataSource.LH_ANNOUNCEMENT_PAGE, request);
        return Outcome.STORED;
    }

    /** 연결 장애·서버 오류·호출 제한은 그 공고의 문제가 아니므로 페이지에 남기지 않고 다음 실행에서 바로 다시 받는다. */
    private static boolean isUnreachable(RuntimeException exception) {
        Throwable cause = exception;
        if (exception instanceof ExternalDataCallFailureException failure) {
            cause = failure.getCause();
        }
        return cause instanceof ExternalDataRequestException request
                && (request.isRetryable() || request.isRateLimited());
    }

    private enum Outcome {
        STORED,
        UNREACHABLE,
        UNREADABLE
    }
}

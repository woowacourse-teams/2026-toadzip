package com.toadzip.backend.ingest.kapt.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.ingest.collection.board.service.BoardRequests;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.collection.service.ExternalDataCallFailureException;
import com.toadzip.backend.ingest.collection.service.ExternalDataOutage;
import com.toadzip.backend.ingest.collection.service.ExternalDataRetryExecutor;
import com.toadzip.backend.ingest.failure.service.ExternalDataFailureRecorder;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import com.toadzip.backend.ingest.kapt.domain.KaptListing;
import com.toadzip.backend.ingest.kapt.domain.KaptListingPage;
import com.toadzip.backend.ingest.kapt.repository.KaptClient;
import com.toadzip.backend.ingest.kapt.repository.KaptProperties;
import com.toadzip.backend.ingest.kapt.repository.KaptStore;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 관리비를 이을 K-apt 단지를 모은다. 전국 목록은 일주일마다 받아 두꺼비집 단지가 있는 법정동의 단지만 남기고, 처음 본 단지의 기본정보(주소·
 * 세대수·전용면적)를 실행마다 정한 수만큼 받는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KaptComplexCollectionService {

    private static final Duration LISTING_AGE = Duration.ofDays(7);
    private static final String LISTING_REQUEST = "단지 목록";

    private final KaptClient client;
    private final KaptStore store;
    private final KaptComplexLinks links;
    private final KaptTargets targets;
    private final KaptInitialFill initialFill;
    private final ExternalDataRetryExecutor retryExecutor;
    private final ExternalDataFailureRecorder failures;
    private final KaptProperties properties;
    private final Clock clock;

    public ExternalDataCollectionReport collect() {
        IngestExecutionScope.requireHeld();
        ExternalDataCollectionReport listings = collectListings();
        initialFill.fillMissing();
        return listings.plus(collectInfos());
    }

    private ExternalDataCollectionReport collectListings() {
        Instant now = clock.instant();
        if (store.findLastListedAt().filter(listedAt -> now.isBefore(listedAt.plus(LISTING_AGE))).isPresent()) {
            return ExternalDataCollectionReport.empty(ExternalDataSource.KAPT_COMPLEX.operation());
        }
        BoardRequests requests = requests();
        Map<String, KaptListing> nearby;
        try {
            nearby = nearby(fetchListings(requests));
        }
        catch (ExternalDataCallFailureException | ExternalDataRequestException exception) {
            failures.record(ExternalDataSource.KAPT_COMPLEX, LISTING_REQUEST, exception, log,
                    "K-apt 단지 목록을 받지 못했습니다");
            return report(0, 1, requests, 0);
        }
        store.saveListings(nearby.values());
        failures.resolveStartingWith(ExternalDataSource.KAPT_COMPLEX, LISTING_REQUEST);
        return report(nearby.size(), 0, requests, 0);
    }

    /** 원천이 밝힌 전체 수만큼 받았을 때만 목록으로 쓴다. 한 번에 주는 수가 요청한 수보다 적어도 이어서 받는다. */
    private List<KaptListing> fetchListings(BoardRequests requests) {
        List<KaptListing> listings = new ArrayList<>();
        int page = 1;
        KaptListingPage received = fetchListings(page, requests);
        while (!received.listings().isEmpty()) {
            listings.addAll(received.listings());
            if (listings.size() >= received.totalCount()) {
                return listings;
            }
            page++;
            received = fetchListings(page, requests);
        }
        throw new ExternalDataRequestException("K-apt 단지 목록이 모자랍니다. 전체 " + received.totalCount() + "곳 중 "
                + listings.size() + "곳을 받았습니다.");
    }

    private KaptListingPage fetchListings(int page, BoardRequests requests) {
        return requests.send(LISTING_REQUEST + " pageNo=" + page, () -> client.fetchListings(page));
    }

    /** 한 곳도 없으면 원천의 법정동코드를 잘못 읽은 것으로 본다. */
    private Map<String, KaptListing> nearby(List<KaptListing> listings) {
        Set<String> dongs = links.legalDongCodes();
        Map<String, KaptListing> nearby = listings.stream()
                .filter(listing -> dongs.contains(listing.legalDongCode()))
                .collect(toMap(KaptListing::kaptCode, Function.identity(), (first, second) -> first));
        if (nearby.isEmpty()) {
            throw new ExternalDataRequestException("K-apt 단지 목록에 두꺼비집 단지와 법정동이 같은 단지가 없습니다.");
        }
        return nearby;
    }

    private ExternalDataCollectionReport collectInfos() {
        Instant now = clock.instant();
        List<String> kaptCodes = targets.choose(ExternalDataSource.KAPT_COMPLEX, store.findAllComplexes().stream()
                .filter(complex -> complex.needsInfo(now)).map(KaptComplex::getKaptCode), properties.infosPerRun());
        BoardRequests requests = requests();
        IngestExecutionScope.beginWork("K-apt 단지 기본정보 수집", "단지", kaptCodes.size());
        int stored = 0;
        int failed = 0;
        for (String kaptCode : kaptCodes) {
            if (requests.halted()) {
                break;
            }
            if (collectInfo(kaptCode, requests)) {
                stored++;
            }
            else {
                failed++;
            }
            IngestExecutionScope.workCompleted();
        }
        return report(stored, failed, requests, kaptCodes.size() - stored - failed);
    }

    private boolean collectInfo(String kaptCode, BoardRequests requests) {
        String request = KaptTargets.request(kaptCode);
        try {
            store.saveInfo(kaptCode, requests.send(request, () -> client.fetchBasicInfo(kaptCode)));
        }
        catch (ExternalDataCallFailureException | ExternalDataRequestException exception) {
            failures.record(ExternalDataSource.KAPT_COMPLEX, request, exception, log,
                    "K-apt 단지 기본정보를 받지 못했습니다");
            if (!ExternalDataOutage.causedBy(exception)) {
                store.markFailed(kaptCode);
            }
            return false;
        }
        failures.resolve(ExternalDataSource.KAPT_COMPLEX, request);
        return true;
    }

    private BoardRequests requests() {
        return new BoardRequests(ExternalDataSource.KAPT_COMPLEX, retryExecutor, properties.requestInterval());
    }

    private static ExternalDataCollectionReport report(int stored, int failed, BoardRequests requests, int skipped) {
        return new ExternalDataCollectionReport(ExternalDataSource.KAPT_COMPLEX.operation(), stored, failed,
                requests.callCount(), skipped, requests.rateLimitedCount(), stored);
    }
}

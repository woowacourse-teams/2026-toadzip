package com.toadzip.backend.ingest.lh.result.service;

import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import com.toadzip.backend.announcement.result.repository.RecruitmentResultRepository;
import com.toadzip.backend.announcement.result.service.RecruitmentResultReplacer;
import com.toadzip.backend.ingest.collection.board.service.BoardRequests;
import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.collection.service.ExternalDataCallFailureException;
import com.toadzip.backend.ingest.collection.service.ExternalDataRetryExecutor;
import com.toadzip.backend.ingest.failure.service.ExternalDataFailureRecorder;
import com.toadzip.backend.ingest.lh.result.repository.LhRecruitmentResultClient;
import com.toadzip.backend.ingest.lh.result.repository.LhRecruitmentResultClient.PublishedFile;
import com.toadzip.backend.ingest.lh.result.repository.LhRecruitmentResultParser;
import com.toadzip.backend.ingest.pipeline.service.IngestExecutionScope;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** LH가 매달 새로 올리는 매입임대 모집 결과를 받는다. 저장된 것보다 새 자료가 올라왔을 때만 파일을 받아 통째로 바꾼다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class LhRecruitmentResultCollectionService {

    private static final Duration REQUEST_INTERVAL = Duration.ofSeconds(1);
    private static final String REQUEST = "공공데이터포털 15179716";

    private final LhRecruitmentResultClient client;
    private final LhRecruitmentResultParser parser;
    private final RecruitmentResultRepository results;
    private final RecruitmentResultReplacer replacer;
    private final ExternalDataRetryExecutor retryExecutor;
    private final ExternalDataFailureRecorder failures;

    public ExternalDataCollectionReport collect() {
        IngestExecutionScope.requireHeld();
        BoardRequests requests = new BoardRequests(ExternalDataSource.LH_RECRUITMENT_RESULT, retryExecutor,
                REQUEST_INTERVAL);
        try {
            int stored = replaceIfNewer(requests);
            failures.resolve(ExternalDataSource.LH_RECRUITMENT_RESULT, REQUEST);
            return report(stored, 0, requests);
        }
        catch (ExternalDataCallFailureException | ExternalDataRequestException exception) {
            failures.record(ExternalDataSource.LH_RECRUITMENT_RESULT, REQUEST, exception, log,
                    "LH 모집 결과를 받지 못했습니다");
            return report(0, 1, requests);
        }
    }

    /**
     * 바꿔 넣은 행 수. 자동 실행은 새 자료가 없으면 받지 않아 0이다. 관리자가 직접 시작하면 기준일이 같아도 다시 받는다. 기관이
     * 같은 기준일로 파일을 고쳐 올렸거나 읽는 규칙을 고쳐 배포한 뒤 값을 바로잡는 방법이다.
     */
    private int replaceIfNewer(BoardRequests requests) {
        PublishedFile latest = requests.send(REQUEST, client::findLatest);
        if (IngestExecutionScope.isIncrementalCollection() && isStored(latest)) {
            return 0;
        }
        List<RecruitmentResult> published = parser.parse(requests.send(REQUEST, () -> client.download(latest)));
        replacer.replaceAll(published, latest.dataDate());
        return published.size();
    }

    private boolean isStored(PublishedFile latest) {
        return results.findDataDate().filter(stored -> !latest.dataDate().isAfter(stored)).isPresent();
    }

    private static ExternalDataCollectionReport report(int stored, int failed, BoardRequests requests) {
        return new ExternalDataCollectionReport(ExternalDataSource.LH_RECRUITMENT_RESULT.operation(), stored, failed,
                requests.callCount(), 0, requests.rateLimitedCount(), 1 - failed);
    }
}

package com.toadzip.backend.ingest.kapt.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.failure.service.ExternalDataFailureRecorder;
import com.toadzip.backend.ingest.kapt.domain.KaptFeeItem;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BinaryOperator;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 실패 기록을 보고 이번 실행에서 받을 K-apt 단지를 고른다. 실패 기록은 단지 코드로 시작하는 요청 설명으로 찾는다. */
@Component
@RequiredArgsConstructor
class KaptTargets {

    private static final String REQUEST_PREFIX = "kaptCode=";
    private static final String ITEM = ", 항목=";

    private final ExternalDataFailureRecorder failures;

    static String request(String kaptCode) {
        return REQUEST_PREFIX + kaptCode;
    }

    static String feeRequest(String kaptCode, YearMonth month) {
        return request(kaptCode) + ", searchDate=" + month;
    }

    static String feeItemRequest(String kaptCode, YearMonth month, KaptFeeItem item) {
        return feeRequest(kaptCode, month) + ITEM + item;
    }

    /**
     * 미해결 실패가 없는 단지를 먼저, 그다음은 실패한 지 오래된 단지부터 고른다. 이어서 실패하면 실행을 멈추므로, 늘 실패하는 단지가 앞에 모이면 뒤의
     * 단지에 닿지 못한다.
     */
    List<String> choose(ExternalDataSource source, Stream<String> kaptCodes, int limit) {
        Map<String, Instant> failedAt = failures.findPendingOccurrences(source, REQUEST_PREFIX).entrySet().stream()
                .collect(toMap(failure -> kaptCode(failure.getKey()), Map.Entry::getValue,
                        BinaryOperator.maxBy(Comparator.<Instant>naturalOrder())));
        return kaptCodes.sorted(Comparator.comparing((String kaptCode) -> failedAt.getOrDefault(kaptCode, Instant.MIN))
                .thenComparing(Comparator.naturalOrder())).limit(limit).toList();
    }

    /**
     * 실패한 뒤에 값을 받은 요청을 해결로 바꾼다. 관리비는 어느 항목에서 실패했든 그달 금액을 받았으면 해결이다.
     *
     * @param receivedAt 요청마다 값을 받은 시각
     */
    void resolveReceived(ExternalDataSource source, Map<String, Instant> receivedAt) {
        failures.findPendingOccurrences(source, REQUEST_PREFIX).forEach((request, failedAt) -> {
            Instant received = receivedAt.getOrDefault(request.split(ITEM, 2)[0], Instant.MIN);
            if (!received.isBefore(failedAt)) {
                failures.resolve(source, request);
            }
        });
    }

    private static String kaptCode(String request) {
        return request.substring(REQUEST_PREFIX.length()).split(",", 2)[0];
    }
}

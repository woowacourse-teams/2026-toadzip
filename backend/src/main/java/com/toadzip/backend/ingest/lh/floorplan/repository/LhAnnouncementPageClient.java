package com.toadzip.backend.ingest.lh.floorplan.repository;

import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** LH청약플러스 공고 페이지 HTML을 받는다. 주소는 공고 목록 API가 준 것이고, LH청약플러스 공고 페이지가 아니면 보내지 않는다. */
@Component
public class LhAnnouncementPageClient {

    private static final String PAGE = "https://apply.lh.or.kr/lhapply/apply/wt/wrtanc/selectWrtancInfo.do?";
    // 표본 76건의 페이지는 200~480 KiB다.
    private static final int MAX_RESPONSE_BYTES = 4 * 1024 * 1024;

    private final RestClient client;

    public LhAnnouncementPageClient(@Qualifier("lhAnnouncementPageRestClient") RestClient client) {
        this.client = client;
    }

    public String fetch(String detailUrl) {
        if (detailUrl == null || !detailUrl.startsWith(PAGE)) {
            throw new ExternalDataRequestException("LH 공고 페이지 주소가 아닙니다.");
        }
        try {
            return client.get().uri(uri(detailUrl))
                    .header("Accept", "text/html")
                    .header("User-Agent", "Mozilla/5.0 (compatible; Toadzip/1.0)")
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 429) {
                            throw ExternalDataRequestException.rateLimited("LH 공고 페이지 요청이 호출 제한(429)에 도달했습니다.");
                        }
                        if (status >= 500) {
                            throw ExternalDataRequestException.retryable("LH 공고 페이지 서버 오류: HTTP " + status);
                        }
                        if (status != 200) {
                            throw new ExternalDataRequestException("LH 공고 페이지 요청 실패: HTTP " + status);
                        }
                        byte[] bytes = response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);
                        if (bytes.length == 0 || bytes.length > MAX_RESPONSE_BYTES) {
                            throw new ExternalDataRequestException("LH 공고 페이지가 비어 있거나 4 MiB를 초과합니다.");
                        }
                        return new String(bytes, StandardCharsets.UTF_8);
                    });
        }
        catch (ResourceAccessException exception) {
            throw ExternalDataRequestException.retryable("LH 공고 페이지에 연결하거나 응답을 읽지 못했습니다.", exception);
        }
    }

    /** 주소 하나가 잘못 적혀도 수집 전체를 멈추지 않고 그 공고의 실패로 남긴다. */
    private static URI uri(String detailUrl) {
        try {
            return URI.create(detailUrl);
        }
        catch (IllegalArgumentException exception) {
            throw new ExternalDataRequestException("LH 공고 페이지 주소를 읽지 못했습니다.");
        }
    }
}

package com.toadzip.backend.ingest.source.service;

import com.toadzip.backend.ingest.collection.configuration.ExternalDataIngestProperties;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementBoard;
import com.toadzip.backend.ingest.sh.collection.repository.ShAnnouncementExternalRepository;
import com.toadzip.backend.ingest.source.dto.IngestSourceCategory;
import com.toadzip.backend.ingest.source.dto.IngestSourcePageResponse;
import com.toadzip.backend.ingest.source.repository.IngestSourceQueryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class IngestSourceQueryService {

    private final IngestSourceQueryRepository repository;
    private final String myHomeComplexBaseUrl;
    private final String myHomeAnnouncementBaseUrl;
    private final String lhBaseUrl;

    public IngestSourceQueryService(
            IngestSourceQueryRepository repository,
            ExternalDataIngestProperties properties
    ) {
        this.repository = repository;
        this.myHomeComplexBaseUrl = properties.baseUrl().myhomeComplex();
        this.myHomeAnnouncementBaseUrl = properties.baseUrl().myhomeAnnouncement();
        this.lhBaseUrl = properties.baseUrl().lh();
    }

    @Transactional(readOnly = true)
    public IngestSourcePageResponse findSources(IngestSourceCategory category, int page, int size, String keyword) {
        return repository.findSources(category, page, size, keyword, sourceUrl(category));
    }

    private String sourceUrl(IngestSourceCategory category) {
        return switch (category) {
            case SH_ANNOUNCEMENT -> ShAnnouncementExternalRepository.LIST_URL;
            case GH_ANNOUNCEMENT -> GhAnnouncementBoard.SITE_URL;
            case MYHOME_COMPLEX -> endpoint(myHomeComplexBaseUrl, "rentalHouseGwList");
            case LH_LEASE_CATALOG -> endpoint(lhBaseUrl, "lhLeaseInfo1/lhLeaseInfo1");
            case MYHOME_ANNOUNCEMENT -> endpoint(myHomeAnnouncementBaseUrl, "rsdtRcritNtcList");
            case LH_ANNOUNCEMENT_CATALOG -> endpoint(lhBaseUrl, "lhLeaseNoticeInfo1/lhLeaseNoticeInfo1");
            case LH_ANNOUNCEMENT_DETAIL -> endpoint(lhBaseUrl, "lhLeaseNoticeDtlInfo1/getLeaseNoticeDtlInfo1");
        };
    }

    private String endpoint(String baseUrl, String path) {
        String publicBaseUrl = UriComponentsBuilder.fromUriString(baseUrl)
                .userInfo(null).replaceQuery(null).fragment(null).build().toUriString();
        return publicBaseUrl.replaceAll("/+$", "") + "/" + path;
    }
}

package com.toadzip.backend.ingest.lh.homes.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.announcement.home.dto.AgencyHomeSupply;
import com.toadzip.backend.announcement.home.service.AgencyHomeSupplies;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.collection.history.domain.CollectionSource;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuery;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuerySource;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQueryApiRepository;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQuerySourceRepository;
import com.toadzip.backend.ingest.lh.homes.repository.LhHomeSupplyResponseParser;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * LH 공급정보로 매입임대 공고의 공급 규모를 알려 준다. 상세를 수집한 조회 조건을 그대로 쓴다. 관리자가 주택목록과 견줄 때만 묻고 응답을 저장하지
 * 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class LhHomeSupplies implements AgencyHomeSupplies {

    private final LhAnnouncementQuerySourceRepository sources;
    private final LhAnnouncementQueryApiRepository api;

    @Override
    public Optional<AgencyHomeSupply> find(SourceKey announcement) {
        return Optional.ofNullable(announcement.idOf(AgencyCode.LH))
                .flatMap(panId -> sources.findAllWithParameters(CollectionSource.LH_ANNOUNCEMENT_DETAIL, panId).stream()
                        .findFirst())
                .flatMap(source -> ask(query(source)));
    }

    /** 견줄 값이 없어도 관리자는 주택목록만으로 저장할 수 있으므로, 응답을 받지 못하면 모르는 것으로 둔다. */
    private Optional<AgencyHomeSupply> ask(LhAnnouncementQuery query) {
        try {
            return LhHomeSupplyResponseParser.parse(api.supply(query));
        } catch (ExternalDataRequestException exception) {
            log.warn("event=lh.home_supply.unavailable panId={}", query.panId(), exception);
            return Optional.empty();
        }
    }

    private static LhAnnouncementQuery query(LhAnnouncementQuerySource source) {
        Map<String, String> parameters = source.getRequestParameters();
        return new LhAnnouncementQuery(source.getPanId(), parameters.get("CCR_CNNT_SYS_DS_CD"),
                parameters.get("UPP_AIS_TP_CD"), parameters.get("AIS_TP_CD"), parameters.get("SPL_INF_TP_CD"));
    }
}

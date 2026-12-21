package com.toadzip.backend.ingest.lh.collection.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.toadzip.backend.global.config.TestClock;
import com.toadzip.backend.ingest.lh.collection.LhStorageSchemaTest;
import com.toadzip.backend.ingest.lh.collection.LhStorageSchemaTestConfiguration;
import com.toadzip.backend.ingest.collection.history.domain.CollectionSource;
import com.toadzip.backend.ingest.collection.history.domain.CollectionStatus;
import com.toadzip.backend.ingest.collection.history.repository.SourceCollectionRecordRepository;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailRow;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceSnapshot;
import com.toadzip.backend.ingest.lh.collection.detail.repository.LhAnnouncementDetailRowRepository;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuery;
import com.toadzip.backend.ingest.lh.collection.domain.LhAnnouncementQuerySource;
import com.toadzip.backend.ingest.lh.collection.dto.LhAnnouncementCollectionRequest;
import com.toadzip.backend.ingest.lh.collection.repository.LhAnnouncementQuerySourceRepository;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import com.toadzip.backend.ingest.collection.service.ExternalDataCallCounter;
import com.toadzip.backend.ingest.collection.service.ExternalDataCallFailureException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.ObjectMapper;

@LhStorageSchemaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LhAnnouncementStorageIntegrationTest {


    private static final Instant STARTED_AT = Instant.parse("2026-10-04T00:00:00Z");

    private static final Instant NOW = STARTED_AT.plusSeconds(30);

    private static final UUID EXECUTION_ID = UUID.fromString("3c8c7eb0-e980-4c53-9c84-9c79b8d161d7");

    @Autowired
    private LhAnnouncementQueryCollector collector;

    @Autowired
    private LhAnnouncementQuerySourceRepository sources;

    @Autowired
    private LhAnnouncementDetailRowRepository details;

    @Autowired
    private SourceCollectionRecordRepository records;

    @Autowired
    private TestClock clock;

    @Autowired
    private MockRestServiceServer http;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearStorage() {
        clock.fixAt(NOW, ZoneOffset.UTC);
        http.reset();
        LhStorageSchemaTestConfiguration.clearSources(jdbc);
    }

    @AfterEach
    void verifyHttp() {
        http.verify();
    }

    @Test
    void samePanWithDifferentQueryConditionsCreatesIndependentSource() {
        seedDetail(request(CollectionSource.LH_ANNOUNCEMENT_DETAIL, "PAN-A", "050", 6), "A");
        seedDetail(request(CollectionSource.LH_ANNOUNCEMENT_DETAIL, "PAN-A", "060", 6), "B");

        assertThat(view()).hasSize(2).extracting(SourceView::queryHash).doesNotHaveDuplicates();
    }

    @ParameterizedTest
    @ValueSource(strings = {"panId", "duplicate"})
    void malformedDetailResponsePreservesSuccessfulSource(String invalid) {
        var request = request(CollectionSource.LH_ANNOUNCEMENT_DETAIL, "PAN-A", "050", 6);
        seedDetail(request, "단지");
        var previous = view();
        String payload = payload(request, "dsSbd", List.of(Map.of("LCC_NT_NM", "단지")));
        payload = switch (invalid) {
            case "panId" -> payload.replace("\"PAN_ID\":\"PAN-A\"", "\"PAN_ID\":\"PAN-B\"");
            case "duplicate" -> payload.replace("{\"resHeader\"", "{\"dsSbd\":[]},{\"resHeader\"");
            default -> throw new IllegalArgumentException(invalid);
        };
        expectPayload(request, payload);

        assertThatThrownBy(() -> collect(request)).isInstanceOf(ExternalDataCallFailureException.class)
                .hasCauseInstanceOf(ExternalDataRequestException.class);

        assertThat(view()).isEqualTo(previous);
        assertFailed();
    }

    @Test
    void emptyDetailCannotReplacePreviousSuccessfulDetails() {
        var request = request(CollectionSource.LH_ANNOUNCEMENT_DETAIL, "PAN-A", "050", 6);
        expect(request, "dsSbd", List.of(Map.of("LCC_NT_NM", " 단지 ", "LGDN_ADR", " 원문 주소 ")));
        collect(request);
        var previous = view();
        http.reset();
        expect(request, "dsSbd", List.of());

        assertThatThrownBy(() -> collect(request)).isInstanceOf(EmptyLhDetailReplacementException.class);

        assertThat(view()).isEqualTo(previous);
        assertFailed();
    }

    @Test
    void detailKeepsResponseFieldsAndAllowsExistingPartialDatasetReplacement() {
        var request = request(CollectionSource.LH_ANNOUNCEMENT_DETAIL, "PAN-A", "050", 6);
        expect(request, "dsSbd", List.of(Map.of("LCC_NT_NM", " 단지 ", "LGDN_ADR", " 원문 주소 "),
                Map.of("LCC_NT_NM", " 단지 B ", "LGDN_ADR", " 주소 B ")));
        collect(request);
        http.reset();
        expect(request, "dsSbd", List.of(Map.of("LCC_NT_NM", " 단지 ", "LGDN_ADR", " 새 주소 ")));

        collect(request);

        assertThat(view()).singleElement().satisfies(source ->
                assertThat(source.details()).singleElement().satisfies(row -> {
                    assertThat(row.complexName()).isEqualTo(" 단지 ");
                    assertThat(row.address()).isEqualTo(" 새 주소 ");
                }));
    }

    private LhAnnouncementCollectionRequest request(
            CollectionSource source, String panId, String supplyType, int version
    ) {
        return new LhAnnouncementCollectionRequest(EXECUTION_ID, source,
                new LhAnnouncementQuery(panId, "01", "06", "10", supplyType), version, STARTED_AT);
    }

    private void seedDetail(LhAnnouncementCollectionRequest request, String complexName) {
        expect(request, "dsSbd", List.of(Map.of("LCC_NT_NM", complexName)));
        collect(request);
        http.reset();
    }

    private List<SourceView> view() {
        return new TransactionTemplate(transactionManager).execute(status -> sources.findAll().stream()
                .sorted(Comparator.comparing(LhAnnouncementQuerySource::getQueryHash))
                .map(source -> new SourceView(source.getId(), source.getVersion(), source.getQueryHash(),
                        source.getRequestHash(), source.getCollectedAt(), source.isVerifiedEmpty(),
                        source.getLastCollectionRecord().getId(),
                        details.findAllBySourceIdOrderBySourceOrderAsc(source.getId()).stream()
                                .map(LhAnnouncementDetailRow::snapshot).toList())).toList());
    }

    private void assertFailed() {
        assertThat(records.findAll()).filteredOn(record -> record.getStatus() == CollectionStatus.FAILED).hasSize(1);
        assertThat(records.findAll()).noneMatch(record -> record.getStatus() == CollectionStatus.RUNNING);
    }

    private void expect(LhAnnouncementCollectionRequest request, String dataset, List<?> rows) {
        expectPayload(request, payload(request, dataset, rows));
    }

    private void expectPayload(LhAnnouncementCollectionRequest request, String payload) {
        http.expect(httpRequest -> {
            var query = UriComponentsBuilder.fromUri(httpRequest.getURI()).build().getQueryParams();
            request.query().parameters().forEach((name, value) -> assertThat(query.getFirst(name)).isEqualTo(value));
        }).andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));
    }

    private String payload(LhAnnouncementCollectionRequest request, String dataset, List<?> rows) {
        return mapper.writeValueAsString(List.of(Map.of("dsSch", List.of(request.query().parameters())),
                Map.of(dataset, rows), Map.of("resHeader", List.of(Map.of("SS_CODE", "Y")))));
    }

    private record SourceView(
            Long id, long version, String queryHash, String requestHash, Instant collectedAt, boolean verifiedEmpty,
            UUID recordId, List<LhAnnouncementDetailSourceSnapshot> details
    ) {
    }

    /** 운영처럼 실행 확인 뒤 수집기의 시계로 요청을 다시 만든다. */
    private int collect(LhAnnouncementCollectionRequest request) {
        return collector.collect(startedAt -> new LhAnnouncementCollectionRequest(request.executionId(),
                request.source(), request.query(), request.collectionVersion(), startedAt), new ExternalDataCallCounter());
    }
}

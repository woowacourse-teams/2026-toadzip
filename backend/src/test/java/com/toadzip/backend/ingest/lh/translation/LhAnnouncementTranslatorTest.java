package com.toadzip.backend.ingest.lh.translation;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.collection.fixture.LhAnnouncementDetailFixtures;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSnapshot;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.domain.LhAnnouncementCatalogSourceView;
import com.toadzip.backend.ingest.lh.collection.detail.domain.LhAnnouncementDetailSourceView;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class LhAnnouncementTranslatorTest {

    private static final String PAN_ID = "100";

    private final LhAnnouncementTranslator translator = new LhAnnouncementTranslator(
            new LhAnnouncementEnrichmentMapper());

    @Test
    void 접수_일정이_있으면_접수_종료일을_일정에서_읽고_공고목록_마감일은_지문에_넣지_않는다() throws IOException {
        List<LhAnnouncementDetailSourceView> details = details();

        AgencyAnnouncementTranslation closingOn20 = translator.translate(
                translator.source(catalog("임대 모집", "2026.10.20"), details)).orElseThrow();
        AgencyAnnouncementTranslation closingOn25 = translator.translate(
                translator.source(catalog("임대 모집", "2026.10.25"), details)).orElseThrow();

        assertThat(closingOn20.snapshot().schedule().applicationEndDate()).isEqualTo(LocalDate.of(2026, 9, 29));
        assertThat(closingOn20.snapshot().fingerprintValues()).isEqualTo(closingOn25.snapshot().fingerprintValues());
    }

    @Test
    void 접수_일정이_없으면_시작일을_몰라_접수_기간은_비우고_공고목록_마감일은_지문에_넣는다() {
        AgencyAnnouncementTranslation closingOn20 = translator.translate(
                translator.source(catalog("임대 모집", "2026.10.20"), List.of())).orElseThrow();
        AgencyAnnouncementTranslation closingOn25 = translator.translate(
                translator.source(catalog("임대 모집", "2026.10.25"), List.of())).orElseThrow();

        assertThat(closingOn20.snapshot().schedule().applicationStartDate()).isNull();
        assertThat(closingOn20.snapshot().schedule().applicationEndDate()).isNull();
        assertThat(closingOn20.snapshot().fingerprintValues()).isNotEqualTo(closingOn25.snapshot().fingerprintValues());
    }

    /** 저장된 원천 지문과 같아야 하므로 구분자·항목 순서·일정 행 정렬을 값으로 고정한다. 바뀌면 모든 LH 공고의 원천 확인이 다시 켜진다. */
    @Test
    void 이미_저장된_원천_지문과_같은_값을_만든다() throws IOException {
        AgencyAnnouncementTranslation translation = translator.translate(
                translator.source(catalog("임대 모집", "2026.10.20"), details())).orElseThrow();

        assertThat(translation.snapshot().fingerprintValues()).containsExactly(
                "임대 모집\u001f2026-09-01\u001fhttps://apply.lh.or.kr/100\u001fNATIONAL_RENTAL",
                "APPLICATION\u001f접수\u001f2026-09-29T00:00\u001f2026-09-29T00:00\u001fnull",
                "DOCUMENT_SUBMISSION\u001f서류제출\u001f2026-10-13T00:00\u001f2026-10-16T00:00\u001fnull",
                "ETC\u001f서류제출 대상자 발표\u001f2026-10-13T00:00\u001f2026-10-13T00:00\u001fnull",
                "WINNER_ANNOUNCEMENT\u001f당첨자 발표\u001f2027-01-15T00:00\u001f2027-01-15T00:00\u001fnull");
    }

    @Test
    void 공고_값에_쓰지_않는_일정_행만_바뀌어도_지문이_달라진다() throws IOException {
        AgencyAnnouncementTranslation before = translator.translate(
                translator.source(catalog("임대 모집", "2026.10.20"), details())).orElseThrow();
        AgencyAnnouncementTranslation documentTargetMoved = translator.translate(
                translator.source(catalog("임대 모집", "2026.10.20"), details("2026.10.14"))).orElseThrow();

        assertThat(documentTargetMoved.snapshot().schedule()).isEqualTo(before.snapshot().schedule());
        assertThat(documentTargetMoved.snapshot().fingerprintValues()).isNotEqualTo(before.snapshot().fingerprintValues());
    }

    @Test
    void 원천이_주지_않은_공고명은_모르는_값으로_남기고_공급유형을_정할_수_없는_원천은_번역하지_않는다() {
        AgencyAnnouncementTranslation blankName = translator.translate(
                translator.source(catalog(" ", "2026.10.20"), List.of())).orElseThrow();

        assertThat(blankName.snapshot().name()).isNull();
        assertThat(blankName.snapshot().recruitmentType()).isNull();
        assertThat(blankName.snapshot().supplyType()).isEqualTo(RentalType.NATIONAL_RENTAL);
        assertThat(translator.translate(translator.source(catalog("임대 모집", "2026.10.20", "99"), List.of()))).isEmpty();
    }

    @Test
    void 매입임대는_접수_기간과_함께_번역하고_주택목록이_없으면_이미_있는_공고에만_쓰게_한다() throws IOException {
        List<LhAnnouncementDetailSourceView> details = LhAnnouncementDetailFixtures.sources(PAN_ID,
                response("/ingest/lh/detail-136-excerpt.json"));
        List<LhAnnouncementDetailSourceView> withoutHomeList = details.stream()
                .filter(row -> row.getName() == null || !row.getName().endsWith(".xlsx")).toList();

        AgencyAnnouncementTranslation translation = translator.translate(
                translator.source(purchasedCatalog(), details)).orElseThrow();

        assertThat(translation.snapshot().supplyType()).isEqualTo(RentalType.PURCHASED_RENTAL);
        assertThat(translation.snapshot().schedule()).isEqualTo(new AgencyAnnouncementSnapshot.Schedule(
                LocalDate.of(2026, 10, 27), LocalDate.of(2026, 10, 29), LocalDate.of(2026, 11, 26)));
        assertThat(translation.complexHints()).isEmpty();
        assertThat(withoutHomeList).hasSize(details.size() - 1);
        assertThat(translation.continuesOnly()).isFalse();
        assertThat(translator.translate(translator.source(purchasedCatalog(), withoutHomeList)).orElseThrow().continuesOnly()).isTrue();
    }

    private static LhAnnouncementCatalogSourceView purchasedCatalog() {
        return LhAnnouncementCatalogSourceView.read(1L, Instant.EPOCH, Instant.EPOCH, true,
                new LhAnnouncementCatalogSnapshot(PAN_ID, "03", "13", "26", "136", "일반 매입임대주택 입주자 모집 공고",
                        "공고중", "2026.10.07", "2026.10.07", "2026.10.29", "https://apply.lh.or.kr/" + PAN_ID, null));
    }

    private JsonNode response(String path) throws IOException {
        try (InputStream input = getClass().getResourceAsStream(path)) {
            return JsonMapper.builder().build().readTree(input);
        }
    }

    private static LhAnnouncementCatalogSourceView catalog(String name, String closingDate) {
        return catalog(name, closingDate, "07");
    }

    private static LhAnnouncementCatalogSourceView catalog(String name, String closingDate, String typeCode) {
        return LhAnnouncementCatalogSourceView.read(1L, Instant.EPOCH, Instant.EPOCH, true,
                new LhAnnouncementCatalogSnapshot(PAN_ID, "03", "06", typeCode, "062", name, "공고중", "2026.09.01",
                        "2026.09.01", closingDate, "https://apply.lh.or.kr/" + PAN_ID, null));
    }

    private List<LhAnnouncementDetailSourceView> details() throws IOException {
        return details(null);
    }

    /** 실응답 발췌. 서류제출 대상자 발표일을 주면 그 날짜로 바꾼다. */
    private List<LhAnnouncementDetailSourceView> details(String documentTargetDate) throws IOException {
        JsonNode response = response("/ingest/lh/detail-062-excerpt.json");
        if (documentTargetDate != null) {
            ((ObjectNode) response.get(1).get("dsSplScdl").get(0)).put("PPR_SBM_OPE_ANC_DT", documentTargetDate);
        }
        return LhAnnouncementDetailFixtures.sources(PAN_ID, response);
    }
}

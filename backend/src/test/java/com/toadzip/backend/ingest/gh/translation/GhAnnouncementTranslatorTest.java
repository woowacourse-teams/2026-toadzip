package com.toadzip.backend.ingest.gh.translation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementBoard;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSnapshot;
import com.toadzip.backend.ingest.gh.collection.domain.GhAnnouncementSource;
import com.toadzip.backend.ingest.domain.SourceAttachment;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.refinement.domain.ComplexHint;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;

class GhAnnouncementTranslatorTest {

    private static final LocalDate POSTED = LocalDate.of(2026, 9, 1);

    private final GhAnnouncementTranslator translator = new GhAnnouncementTranslator();

    @Test
    void 게시판_값과_공급유형으로_지문을_만들고_지구와_첨부를_읽는다() {
        AgencyAnnouncementTranslation translation = translator.translate(source("국민임대", """
                [{"name":"다산 6단지","address":"경기도 남양주시 다산동 6107"},{"name":" ","address":"x"}]
                """, """
                [{"atchFileSn":"7","atchFileDtlSn":"1","fileName":"공고문.pdf","downloadUrl":"https://gh.or.kr/f/7"}]
                """)).orElseThrow();

        assertThat(translation.snapshot().supplyType()).isEqualTo(RentalType.NATIONAL_RENTAL);
        assertThat(translation.snapshot().schedule()).isNull();
        assertThat(translation.snapshot().fingerprintValues())
                .containsExactly("제목", "2026-09-01", "https://gh.or.kr/801", "NATIONAL_RENTAL");
        assertThat(translation.complexHints()).containsExactly(new ComplexHint("다산 6단지", "경기도 남양주시 다산동 6107", null));
        assertThat(translation.attachments())
                .containsExactly(new SourceAttachment("7:1", "공고문.pdf", "https://gh.or.kr/f/7"));
    }

    @Test
    void 모르는_공급유형은_null로_두고_지문에도_null로_남기며_읽지_못한_지구와_첨부는_null이다() {
        AgencyAnnouncementTranslation translation = translator.translate(source("기타유형", null, null)).orElseThrow();

        assertThat(translation.snapshot().supplyType()).isNull();
        assertThat(translation.snapshot().fingerprintValues()).last().isEqualTo("null");
        assertThat(translation.complexHints()).isNull();
        assertThat(translation.attachments()).isNull();
    }

    @Test
    void 깨진_지구_JSON은_번역하지_않고_실패한다() {
        assertThatThrownBy(() -> translator.translate(source("국민임대", "[{", null)))
                .isInstanceOf(JacksonException.class);
    }

    private static GhAnnouncementSource source(String supplyType, String districts, String attachments) {
        return GhAnnouncementSource.from(new GhAnnouncementSnapshot(GhAnnouncementBoard.RENTAL_HOUSE, "801", "01",
                "제목", supplyType, "남양주시", POSTED, null, "접수중", "https://gh.or.kr/801", null, districts, null,
                null, null, attachments), Instant.EPOCH);
    }
}

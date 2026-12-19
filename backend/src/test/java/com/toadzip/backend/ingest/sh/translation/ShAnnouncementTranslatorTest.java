package com.toadzip.backend.ingest.sh.translation;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.ingest.domain.SourceAttachment;
import com.toadzip.backend.ingest.refinement.domain.AgencyAnnouncementTranslation;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSnapshot;
import com.toadzip.backend.ingest.sh.collection.domain.ShAnnouncementSource;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class ShAnnouncementTranslatorTest {

    private static final String BODY = """
            ■ 접수일
            ○ 인터넷 접수: 2026. 9. 9.(수) 10:00 ~ 9. 11.(금) 17:00
            ■ 당첨자발표: 2027.01.29.(금) 예정
            """;

    private final ShAnnouncementTranslator translator = new ShAnnouncementTranslator(new ShAnnouncementBodyParser());

    @Test
    void 본문이_있으면_일정을_읽고_일정_세_날짜까지_지문에_넣는다() {
        AgencyAnnouncementTranslation translation = translator.translate(source(BODY, """
                [{"brdId":"B1","fileSeq":"2","oriFileNm":"공고문.pdf","downloadUrl":"https://i-sh.co.kr/f/2"}]
                """)).orElseThrow();

        assertThat(translation.snapshot().schedule()).isEqualTo(new AgencyAnnouncementSnapshot.Schedule(
                LocalDate.of(2026, 9, 9), LocalDate.of(2026, 9, 11), LocalDate.of(2027, 1, 29)));
        assertThat(translation.snapshot().fingerprintValues()).containsExactly("제목", "2026-09-01",
                "https://i-sh.co.kr/301", "2026-09-09", "2026-09-11", "2027-01-29");
        assertThat(translation.attachments())
                .containsExactly(new SourceAttachment("B1:2", "공고문.pdf", "https://i-sh.co.kr/f/2"));
    }

    @Test
    void 본문을_못_읽으면_일정은_모르는_값이고_지문은_게시판_값만_쓰며_못_읽은_첨부는_null이다() {
        AgencyAnnouncementTranslation translation = translator.translate(source(null, null)).orElseThrow();

        assertThat(translation.snapshot().schedule()).isNull();
        assertThat(translation.snapshot().supplyType()).isNull();
        assertThat(translation.snapshot().fingerprintValues())
                .containsExactly("제목", "2026-09-01", "https://i-sh.co.kr/301");
        assertThat(translation.attachments()).isNull();
    }

    private static ShAnnouncementSource source(String bodyText, String attachments) {
        return ShAnnouncementSource.from(new ShAnnouncementSnapshot("301", "제목", "주거복지처",
                LocalDate.of(2026, 9, 1), "https://i-sh.co.kr/301", null, bodyText, attachments), Instant.EPOCH);
    }
}

package com.toadzip.backend.ingest.lh.translation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.ingest.collection.fixture.LhAnnouncementDetailFixtures;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhAnnouncementEnrichmentData;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementEnrichmentMapper.LhScheduleData;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class LhAnnouncementEnrichmentMapperTest {

    private static final String PAN_ID = "100";

    private final LhAnnouncementEnrichmentMapper mapper = new LhAnnouncementEnrichmentMapper();

    @Test
    void 국민임대_실응답에서_접수와_서류대상자_발표와_당첨자_발표를_구분한다() throws Exception {
        var result = mapDetailFixture("062");

        assertThat(result.schedules()).extracting(LhScheduleData::type, LhScheduleData::name,
                        LhScheduleData::startAt, LhScheduleData::endAt)
                .contains(
                        tuple(ScheduleType.APPLICATION, "접수", LocalDateTime.of(2026, 9, 29, 0, 0),
                                LocalDateTime.of(2026, 9, 29, 0, 0)),
                        tuple(ScheduleType.ETC, "서류제출 대상자 발표", LocalDateTime.of(2026, 10, 13, 0, 0),
                                LocalDateTime.of(2026, 10, 13, 0, 0)),
                        tuple(ScheduleType.WINNER_ANNOUNCEMENT, "당첨자 발표", LocalDateTime.of(2027, 1, 15, 0, 0),
                                LocalDateTime.of(2027, 1, 15, 0, 0))
                );
        assertThat(result.schedules()).filteredOn(row -> row.type() == ScheduleType.WINNER_ANNOUNCEMENT)
                .hasSize(1);
    }

    @Test
    void 공공임대_실응답의_당첨자_발표와_당첨자_서류제출_일정을_보존한다() throws Exception {
        var result = mapDetailFixture("060");

        assertThat(result.schedules()).extracting(LhScheduleData::type, LhScheduleData::startAt, LhScheduleData::endAt)
                .containsExactly(
                        tuple(ScheduleType.APPLICATION, LocalDateTime.of(2026, 9, 29, 9, 0),
                                LocalDateTime.of(2026, 9, 30, 16, 0)),
                        tuple(ScheduleType.WINNER_ANNOUNCEMENT, LocalDateTime.of(2026, 10, 6, 0, 0),
                                LocalDateTime.of(2026, 10, 6, 0, 0)),
                        tuple(ScheduleType.DOCUMENT_SUBMISSION, LocalDateTime.of(2026, 10, 7, 0, 0),
                                LocalDateTime.of(2026, 10, 14, 0, 0))
                );
    }

    private LhAnnouncementEnrichmentData mapDetailFixture(String type) throws Exception {
        try (var input = getClass().getResourceAsStream("/ingest/lh/detail-" + type + "-excerpt.json")) {
            var details = LhAnnouncementDetailFixtures.sources(PAN_ID,
                    JsonMapper.builder().build().readTree(input));
            return mapper.map(PAN_ID, details);
        }
    }

    @Test
    void 날짜만_있는_접수_기간을_시작일과_종료일로_보강한다() {
        var details = LhAnnouncementDetailFixtures.sources(PAN_ID,
                JsonMapper.builder().build().readTree("""
                        [{"dsSplScdl":[{"ACP_DTTM":"2026.09.14 ~ 2026.09.15"}]}]
                        """));

        var result = mapper.map(PAN_ID, details);

        assertThat(result.schedules()).singleElement().satisfies(schedule -> {
            assertThat(schedule.startAt()).isEqualTo(LocalDateTime.of(2026, 9, 14, 0, 0));
            assertThat(schedule.endAt()).isEqualTo(LocalDateTime.of(2026, 9, 15, 0, 0));
        });
    }

    @Test
    void 별도_안내인_접수_기간은_일정을_만들지_않는다() {
        var details = LhAnnouncementDetailFixtures.sources(PAN_ID,
                JsonMapper.builder().build().readTree("""
                        [{"dsSplScdl":[{"ACP_DTTM":"별도 안내"}]}]
                        """));

        assertThat(mapper.map(PAN_ID, details).schedules()).isEmpty();
    }

    @Test
    void 계약_종료일이_미정이면_계약_일정만_빼고_나머지_일정은_정제한다() {
        var details = LhAnnouncementDetailFixtures.sources(PAN_ID,
                JsonMapper.builder().build().readTree("""
                        [{"dsSplScdl":[{"ACP_DTTM":"2026.09.14 ~ 2026.09.15",
                          "CTRT_ST_DT":"2027.02.22","CTRT_ED_DT":"9999.12.31"}]}]
                        """));

        assertThat(mapper.map(PAN_ID, details).schedules())
                .extracting(LhScheduleData::type)
                .containsExactly(ScheduleType.APPLICATION);
    }

    @Test
    void 계약_시작일이_미정이면_계약_일정만_빼고_나머지_일정은_정제한다() {
        var details = LhAnnouncementDetailFixtures.sources(PAN_ID,
                JsonMapper.builder().build().readTree("""
                        [{"dsSplScdl":[{"ACP_DTTM":"2026.09.14 ~ 2026.09.15",
                          "CTRT_ST_DT":"9999.12.31","CTRT_ED_DT":"2027.02.24"}]}]
                        """));

        assertThat(mapper.map(PAN_ID, details).schedules())
                .extracting(LhScheduleData::type)
                .containsExactly(ScheduleType.APPLICATION);
    }

    @Test
    void 계약_시작일과_종료일이_모두_있으면_계약_일정을_만든다() {
        var details = LhAnnouncementDetailFixtures.sources(PAN_ID,
                JsonMapper.builder().build().readTree("""
                        [{"dsSplScdl":[{"CTRT_ST_DT":"2027.02.22","CTRT_ED_DT":"2027.02.24"}]}]
                        """));

        assertThat(mapper.map(PAN_ID, details).schedules()).singleElement().satisfies(schedule -> {
            assertThat(schedule.type()).isEqualTo(ScheduleType.CONTRACT);
            assertThat(schedule.startAt()).isEqualTo(LocalDateTime.of(2027, 2, 22, 0, 0));
            assertThat(schedule.endAt()).isEqualTo(LocalDateTime.of(2027, 2, 24, 0, 0));
        });
    }
}

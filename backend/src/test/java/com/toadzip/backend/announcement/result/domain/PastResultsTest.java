package com.toadzip.backend.announcement.result.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PastResultsTest {

    private static final RecruitmentPlace DONG_GU = new RecruitmentPlace("대구광역시", "동구");
    private static final LocalDate MARCH = LocalDate.of(2026, 3, 27);
    private static final LocalDate JUNE = LocalDate.of(2026, 6, 26);

    @Test
    void 같은_날_공고한_신청할_곳을_한_회차로_합쳐_최근부터_보인다() {
        PastResults results = PastResults.of(List.of(
                result(MARCH, "동구1", 3, 30), result(JUNE, "동구2", 6, 12), result(JUNE, "동구1", 3, 48)));

        List<RecruitmentRound> rounds = results.latest(5);

        assertThat(rounds).extracting(RecruitmentRound::announcementDate).containsExactly(JUNE, MARCH);
        assertThat(rounds.getFirst().recruitCount()).isEqualTo(9);
        assertThat(rounds.getFirst().applicantCount()).isEqualTo(60);
        assertThat(rounds.getFirst().results()).extracting(RecruitmentResult::unitName).containsExactly("동구1", "동구2");
    }

    @Test
    void 띄어쓰기와_괄호만_다른_이름을_같은_곳으로_본다() {
        PastResults results = PastResults.of(List.of(
                result(MARCH, "전북전주시(완산구)", 3, 30), result(JUNE, "전북 전주시 완산구", 3, 48),
                result(JUNE, "전북전주시(덕진구)", 3, 9)));

        assertThat(results.ofUnit("전북 전주시(완산구)", 5)).extracting(RecruitmentRound::applicantCount)
                .containsExactly(48, 30);
    }

    @Test
    void 한_건물을_면적마다_따로_모집했으면_한_회차로_합친다() {
        PastResults results = PastResults.of(List.of(
                result(JUNE, "경남 김해시(경보더숨시티) - 60㎡ 미만", 33, 22),
                result(JUNE, "경남 김해시(경보더숨시티) - 60~70㎡", 10, 19),
                result(JUNE, "경남 김해시(구산동 일동미라주) - 80㎡ 이상", 5, 7)));

        List<RecruitmentRound> rounds = results.ofUnit("경남 김해시 (경보더숨시티)", 5);

        assertThat(rounds).singleElement().satisfies(round -> {
            assertThat(round.recruitCount()).isEqualTo(43);
            assertThat(round.applicantCount()).isEqualTo(41);
            assertThat(round.results()).hasSize(2);
        });
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            26-7 미추홀구 | 26-4 미추홀구
            26-7 미추홀구 | 25-1(수시) 미추홀구
            26-7 미추홀구 | (수시)25-1 미추홀구
            26-7 남동구(렉스타운) | 25-3 수시 남동구(렉스타운)
            25-2 부천원미(더 포레스트) | 24-4 부천원미(더 포레스트) - 70~80㎡
            청년매입임대(청주시 상당구)_20260326 공고 | 청년매입임대(청주시 상당구)_2024.03.28 공고
            청년매입임대(청주시 상당구)_20260326 공고 | 청년매입임대(청주시 상당구)_250327공고
            261001공고_든든전세주택(청주시) - 80㎡ 이상 | 260818공고_든든전세주택(청주시) - 85㎡ 미만
            [260819공고]든든전세_청주시 | [250619공고]든든전세_청주시 - 85㎡ 미만
            """)
    void 이름에_붙인_회차와_공고일이_달라도_같은_곳으로_본다(String recruiting, String past) {
        PastResults results = PastResults.of(List.of(result(MARCH, past, 3, 30)));

        assertThat(results.ofUnit(recruiting, 5)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            26-7 중구 | 26-4 서구
            26-7 서구(청라동) | 26-4 서구
            부산광역시 수영구 광남로 186-4 | 부산광역시 수영구 광남로 186-7
            동대문장안동(월튼파크뷰) | 동대문장안동(월튼파크뷰Ⅱ)
            - | .
            """)
    void 회차와_공고일을_떼도_이름이_다르면_잇지_않는다(String recruiting, String past) {
        PastResults results = PastResults.of(List.of(result(MARCH, past, 3, 30)));

        assertThat(results.ofUnit(recruiting, 5)).isEmpty();
    }

    @Test
    void 이름이_일부만_같은_곳은_잇지_않는다() {
        PastResults results = PastResults.of(List.of(result(MARCH, "동구10", 3, 30)));

        assertThat(results.ofUnit("동구1", 5)).isEmpty();
    }

    @Test
    void 기존_임차인만_받은_모집은_합치지_않는다() {
        PastResults results = PastResults.of(List.of(result(JUNE, "동구1", 3, 48),
                result("분양전환형 든든전세주택 입주자 모집공고(기존임차인)", JUNE, "동구2", 29, 29),
                result("분양전환형 든든전세주택 입주자 모집공고(기존 임차인)", MARCH, "동구1", 29, 104)));

        assertThat(results.latest(5)).singleElement()
                .satisfies(round -> assertThat(round.recruitCount()).isEqualTo(3));
    }

    private static RecruitmentResult result(LocalDate date, String unitName, int recruitCount, int applicantCount) {
        return result("청년 매입임대주택 모집공고", date, unitName, recruitCount, applicantCount);
    }

    private static RecruitmentResult result(String announcementName, LocalDate date, String unitName, int recruitCount,
            int applicantCount) {
        return new RecruitmentResult(PurchasedRentalProgram.YOUTH, announcementName, date, DONG_GU, unitName,
                1, recruitCount, applicantCount, date.plusMonths(2), null, new Cutline("1순위", 5));
    }
}

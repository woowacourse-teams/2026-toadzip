package com.toadzip.backend.ingest.lh.result.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.announcement.result.domain.Cutline;
import com.toadzip.backend.announcement.result.domain.PurchasedRentalProgram;
import com.toadzip.backend.announcement.result.domain.RecruitmentPlace;
import com.toadzip.backend.announcement.result.domain.RecruitmentResult;
import com.toadzip.backend.ingest.collection.repository.external.ExternalDataRequestException;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LhRecruitmentResultParserTest {

    private static final String HEADER = "\uFEFF지역본부,임대유형,공고명,공고일,지자체_시도명,지자체_시군구,주택군,공급호수,모집인원,신청건수,"
            + "발표일,당첨자 최저순위,당첨자 최저점수,예비자 최저순위,예비자 최저점수\r\n";
    private static final String ROW = "강원지역본부,신혼·신생아매입임대Ⅱ(전세형),"
            + "\"[강원] 24년 1차 신혼,신생아 매입임대주택Ⅱ(전세형) 예비입주자 모집공고\",2024-03-28,강원특별자치도,강릉시,"
            + "신혼신생아매입임대2(강원 강릉시),2,6,11,2024-06-14,,,3순위,4\r\n";

    private final LhRecruitmentResultParser parser = new LhRecruitmentResultParser();

    @Test
    void 쉼표가_든_공고명과_예비자만_뽑은_결과를_읽는다() {
        List<RecruitmentResult> results = parser.parse(HEADER + ROW);

        assertThat(results).containsExactly(new RecruitmentResult(PurchasedRentalProgram.NEWLYWED_JEONSE,
                "[강원] 24년 1차 신혼,신생아 매입임대주택Ⅱ(전세형) 예비입주자 모집공고", LocalDate.of(2024, 3, 28),
                new RecruitmentPlace("강원특별자치도", "강릉시"), "신혼신생아매입임대2(강원 강릉시)", 2, 6, 11,
                LocalDate.of(2024, 6, 14), null, new Cutline("3순위", 4)));
    }

    @Test
    void 점수가_없는_순위와_0점을_구분한다() {
        String withoutScore = ROW.replace(",3순위,4", ",무순위,");
        String zero = ROW.replace(",3순위,4", ",무순위,0");

        assertThat(parser.parse(HEADER + withoutScore + zero)).extracting(RecruitmentResult::waitlist)
                .containsExactly(new Cutline("무순위", null), new Cutline("무순위", 0));
    }

    @Test
    void 뽑힌_사람이_없으면_커트라인을_비운다() {
        assertThat(parser.parse(HEADER + ROW.replace(",3순위,4", ",,"))).extracting(RecruitmentResult::waitlist)
                .containsOnlyNulls();
    }

    @ParameterizedTest
    @ValueSource(strings = {",3순위,4,넘친칸", ",3순위", ",3순위,사점"})
    void 읽을_수_없는_줄이_있으면_파일_전체를_받지_않는다(String ending) {
        String broken = ROW.replace(",3순위,4", ending);

        assertThatThrownBy(() -> parser.parse(HEADER + ROW + broken)).isInstanceOf(ExternalDataRequestException.class);
    }

    @Test
    void 모르는_임대유형이_생기면_받지_않는다() {
        String unknown = ROW.replace("신혼·신생아매입임대Ⅱ(전세형)", "고령자매입임대");

        assertThatThrownBy(() -> parser.parse(HEADER + unknown)).isInstanceOf(ExternalDataRequestException.class);
    }

    @Test
    void 열이_바뀌었거나_점검_화면이면_받지_않는다() {
        assertThatThrownBy(() -> parser.parse("<html>점검 중</html>")).isInstanceOf(ExternalDataRequestException.class);
        assertThatThrownBy(() -> parser.parse(HEADER.replace("신청건수", "접수건수") + ROW))
                .isInstanceOf(ExternalDataRequestException.class);
    }
}

package com.toadzip.backend.ingest.refinement.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.ingest.gh.translation.GhAnnouncementTranslator;
import com.toadzip.backend.ingest.lh.translation.LhAnnouncementTranslator;
import com.toadzip.backend.ingest.sh.translation.ShAnnouncementTranslator;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** 기관 번역기가 정한 정정·취소 표기 규칙. */
class AgencyRevisionRuleTest {

    private static final RevisionRule LH = LhAnnouncementTranslator.REVISION_RULE;
    private static final RevisionRule SH = ShAnnouncementTranslator.REVISION_RULE;
    private static final RevisionRule GH = GhAnnouncementTranslator.REVISION_RULE;

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "(수정) 다산 국민임대 입주자 모집|다산 국민임대 입주자 모집",
            "[수정]다산 국민임대 입주자 모집|다산 국민임대 입주자 모집",
            "[정정] 다산 국민임대  입주자 모집|다산 국민임대 입주자 모집",
            "다산 국민임대 입주자 모집(정정)|다산 국민임대 입주자 모집",
            "다산 국민임대 입주자 모집 (수정)|다산 국민임대 입주자 모집",
            "다산 국민임대 입주자 모집(수정-접수일정)|다산 국민임대 입주자 모집",
            "(수정) 다산 국민임대 입주자 모집(정정)|다산 국민임대 입주자 모집",
    })
    void SH는_앞뒤_정정_표시를_떼고_이름을_맞춘다(String title, String base) {
        assertThat(SH.publicationType(title)).contains(AnnouncementPublicationType.CORRECTION);
        assertThat(SH.baseName(title)).isEqualTo(base);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "[정정공고] 다산 국민임대 예비입주자 모집공고|다산 국민임대 예비입주자 모집공고",
            "(수정) 다산 국민임대 예비입주자 모집공고|다산 국민임대 예비입주자 모집공고",
            "다산 국민임대 예비입주자 모집공고 [정정공고]|다산 국민임대 예비입주자 모집공고",
    })
    void GH는_정정공고_수정_표시를_떼고_이름을_맞춘다(String title, String base) {
        assertThat(GH.publicationType(title)).contains(AnnouncementPublicationType.CORRECTION);
        assertThat(GH.baseName(title)).isEqualTo(base);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "SH|다산 국민임대 입주자 모집 서류심사대상자 발표",
            "SH|다산 국민임대 입주자 모집",
            "SH|[정정공고] 다산 국민임대 입주자 모집",
            "GH|다산 국민임대 예비입주자 모집공고 서류심사대상자 발표",
            "GH|[정정] 다산 국민임대 예비입주자 모집공고",
    })
    void 정정_표시가_없거나_다른_기관의_표시면_정정공고로_보지_않는다(String agency, String title) {
        RevisionRule rule = agency.equals("SH") ? SH : GH;

        assertThat(rule.publicationType(title)).isEmpty();
        assertThat(rule.baseName(title)).isEqualTo(title.strip().replaceAll("\\s+", " "));
    }

    @Test
    void 정정_표시만_다른_두_이름은_같은_이름으로_본다() {
        assertThat(GH.baseName("[정정공고] 모집공고")).isEqualTo(GH.baseName("모집공고"));
    }

    @Test
    void LH는_정정공고_머리말이면_정정으로_분류한다() {
        assertThat(LH.publicationType("[정정공고] 동탄 행복주택 입주자 모집"))
                .contains(AnnouncementPublicationType.CORRECTION);
    }

    @Test
    void LH는_취소공고_머리말이면_취소로_분류한다() {
        assertThat(LH.publicationType("  [취소공고]동탄 행복주택 입주자 모집"))
                .contains(AnnouncementPublicationType.CANCELLATION);
    }

    @Test
    void LH는_머리말이_이름_중간에_있으면_정정_취소공고가_아니다() {
        String name = "동탄 행복주택 [정정공고] 입주자 모집";

        assertThat(LH.publicationType(name)).isEmpty();
        assertThat(LH.baseName(name)).isEqualTo("동탄 행복주택 [정정공고] 입주자 모집");
    }

    @Test
    void LH는_머리말이_여러_개면_첫_머리말로_분류하고_모두_뗀_이름을_원공고_이름으로_쓴다() {
        String name = " [취소공고] [정정공고]  동탄   행복주택\t입주자 모집 ";

        assertThat(LH.publicationType(name)).contains(AnnouncementPublicationType.CANCELLATION);
        assertThat(LH.baseName(name)).isEqualTo("동탄 행복주택 입주자 모집");
    }

    @Test
    void 원공고_이름은_공백만_하나로_맞춘다() {
        assertThat(LH.baseName("  동탄   행복주택 입주자 모집 ")).isEqualTo("동탄 행복주택 입주자 모집");
    }

    @Test
    void 원공고_후보_기간은_게시판_기관이_90일이고_LH는_두지_않는다() {
        LocalDate posted = LocalDate.of(2026, 12, 19);

        assertThat(SH.earliestOriginal(posted)).isEqualTo(LocalDate.of(2026, 9, 20));
        assertThat(GH.earliestOriginal(posted)).isEqualTo(LocalDate.of(2026, 9, 20));
        assertThat(LH.earliestOriginal(posted)).isNull();
    }
}

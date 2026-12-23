package com.toadzip.backend.correction.publication.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.Publication;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.PublicationMode;
import com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.FieldChange;
import com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.NoticeComplex;
import com.toadzip.backend.housing.domain.AgencyCode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

class AutoPublicationCheckTest {

    private static final long NOTICE_ID = 7L;
    private static final String NOTICE_NAME = "모집공고문.pdf";

    private static Publication extracted(long announcementVersion) {
        return new Publication(NOTICE_ID, announcementVersion, "테스트 공고", PublicationMode.APPLY, null, null, null,
                null, null);
    }

    private static AutoPublicationCheck check(Announcement announcement) {
        return new AutoPublicationCheck(announcement, extracted(announcement.getVersion()));
    }

    private static Announcement original() {
        return AnnouncementFixture.announcement().build();
    }

    private static Announcement unpublished() {
        return AnnouncementFixture.announcement().unconfirmed().build();
    }

    private static Announcement correction() {
        Announcement original = original();
        return AnnouncementFixture.announcement()
                .revisionOf(original, original.getSourceAnnouncementIdentifier(),
                        AnnouncementPublicationType.CORRECTION).build();
    }

    private static AnnouncementAttachment attachment(Announcement announcement, long id, String name,
            AttachmentType type) {
        AnnouncementAttachment attachment = AnnouncementAttachment.create(announcement, name, type,
                "https://apply.lh.or.kr/" + id, 0);
        ReflectionTestUtils.setField(attachment, "id", id);
        return attachment;
    }

    private static void assertHeld(ThrowingCallable call, String reason) {
        assertThatThrownBy(call).isInstanceOf(PublicationHold.class).hasMessage(reason);
    }

    @Nested
    class 공고_변경 {

        @Test
        void 최신_추출이고_버전이_같으며_자동_공개가_허용된_공고는_통과한다() {
            assertThatCode(() -> check(original()).verifyUnchanged(true)).doesNotThrowAnyException();
        }

        @Test
        void 최신_추출이_아니면_보류한다() {
            assertHeld(() -> check(original()).verifyUnchanged(false), "공고·원천이 변경되었거나 이미 검토 중입니다.");
        }

        @Test
        void 추출한_뒤_공고_버전이_바뀌면_보류한다() {
            Announcement announcement = original();
            AutoPublicationCheck check = new AutoPublicationCheck(announcement,
                    extracted(announcement.getVersion() + 1));

            assertHeld(() -> check.verifyUnchanged(true), "공고·원천이 변경되었거나 이미 검토 중입니다.");
        }

        /** 자동 공개는 사람이 손대지 않고 확인할 원천 변경이 없는 원공고·정정공고만 공고문으로 값을 정한다. */
        @ParameterizedTest(name = "{0}: 자동 공개 가능={1}")
        @CsvSource({
                "UNTOUCHED,        true",
                "ADMIN_REVISED,    false",
                "SUPPLY_CONFIRMED, false",
                "TRASHED,          false",
                "SOURCE_REVIEW,    false",
                "CORRECTION,       true",
                "CANCELLATION,     false"
        })
        void 사람이_손대지_않고_원천_확인이_없는_취소공고_아닌_공고만_통과한다(String state, boolean allowed) {
            AnnouncementFixture fixture = AnnouncementFixture.announcement().unconfirmed();
            Announcement announcement = switch (state) {
                case "ADMIN_REVISED" -> fixture.adminRevised().build();
                case "SUPPLY_CONFIRMED" -> fixture.supplyConfirmed().build();
                case "TRASHED" -> fixture.trashed().build();
                case "CORRECTION", "CANCELLATION" -> revisionOf(AnnouncementPublicationType.valueOf(state));
                default -> fixture.build();
            };
            if (state.equals("SOURCE_REVIEW")) {
                announcement.observeSource(new AgencyAnnouncementSnapshot(null, null, null, null, null, null, null,
                        List.of()), true);
            }

            if (allowed) {
                assertThatCode(() -> check(announcement).verifyUnchanged(true)).doesNotThrowAnyException();
            } else {
                assertHeld(() -> check(announcement).verifyUnchanged(true), "공고·원천이 변경되었거나 이미 검토 중입니다.");
            }
        }

        private static Announcement revisionOf(AnnouncementPublicationType type) {
            Announcement original = AnnouncementFixture.announcement().build();
            return AnnouncementFixture.announcement()
                    .revisionOf(original, original.getSourceAnnouncementIdentifier(), type).build();
        }
    }

    @Nested
    class 공고일 {

        @Test
        void 원공고는_공고문_모집공고일이_수집한_공고일과_같거나_없으면_통과한다() {
            AutoPublicationCheck check = check(original());

            assertThatCode(() -> check.verifyPostedDate("2026-10-01")).doesNotThrowAnyException();
            assertThatCode(() -> check.verifyPostedDate(null)).doesNotThrowAnyException();
        }

        @Test
        void 원공고의_공고문_모집공고일이_다르면_보류한다() {
            assertHeld(() -> check(original()).verifyPostedDate("2026-09-30"), "수집한 공고일과 PDF 모집공고일이 다릅니다.");
        }

        @Test
        void 정정공고는_공고문_모집공고일이_달라도_통과한다() {
            assertThatCode(() -> check(correction()).verifyPostedDate("2026-09-30")).doesNotThrowAnyException();
        }
    }

    @Nested
    class 공고문_첨부 {

        @Test
        void 추출한_공고문이_지금도_고른_공고문이면_통과한다() {
            Announcement announcement = original();
            AnnouncementAttachment notice = attachment(announcement, NOTICE_ID, NOTICE_NAME, AttachmentType.ANNOUNCEMENT);

            assertThatCode(() -> check(announcement).verifyNotice(List.of(notice), Optional.of(notice), false,
                    NOTICE_NAME)).doesNotThrowAnyException();
        }

        @Test
        void 고를_공고문이_없으면_보류한다() {
            assertHeld(() -> check(original()).verifyNotice(List.of(), Optional.empty(), false, NOTICE_NAME),
                    "공고문 첨부가 변경되었습니다.");
        }

        @Test
        void 취소_첨부가_있으면_고른_공고문이_달라진_것보다_먼저_보류한다() {
            Announcement announcement = original();
            AnnouncementAttachment other = attachment(announcement, 8L, "다른공고문.pdf", AttachmentType.ANNOUNCEMENT);
            AnnouncementAttachment cancellation = attachment(announcement, 9L, "취소.pdf", AttachmentType.CANCELLATION);

            assertHeld(() -> check(announcement).verifyNotice(List.of(other, cancellation), Optional.of(other), false,
                    NOTICE_NAME), "정정·취소 첨부를 확인하세요.");
        }

        @Test
        void 원공고에_붙은_정정_첨부는_보류한다() {
            Announcement announcement = original();
            AnnouncementAttachment notice = attachment(announcement, NOTICE_ID, NOTICE_NAME, AttachmentType.ANNOUNCEMENT);
            AnnouncementAttachment fix = attachment(announcement, 9L, "정정내역.pdf", AttachmentType.CORRECTION);

            assertHeld(() -> check(announcement).verifyNotice(List.of(notice, fix), Optional.of(notice), false,
                    NOTICE_NAME), "정정·취소 첨부를 확인하세요.");
        }

        @Test
        void 정정공고의_공고문을_고르면_정정_첨부가_있어도_통과한다() {
            Announcement announcement = correction();
            AnnouncementAttachment notice = attachment(announcement, NOTICE_ID, NOTICE_NAME, AttachmentType.ANNOUNCEMENT);
            AnnouncementAttachment fix = attachment(announcement, 9L, "정정내역.pdf", AttachmentType.CORRECTION);

            assertThatCode(() -> check(announcement).verifyNotice(List.of(notice, fix), Optional.of(notice), false,
                    NOTICE_NAME)).doesNotThrowAnyException();
        }

        @Test
        void 정정공고라도_공고문_종류가_아닌_첨부를_고르면_정정_첨부를_보류한다() {
            Announcement announcement = correction();
            AnnouncementAttachment fix = attachment(announcement, NOTICE_ID, NOTICE_NAME, AttachmentType.CORRECTION);

            assertHeld(() -> check(announcement).verifyNotice(List.of(fix), Optional.of(fix), false, NOTICE_NAME),
                    "정정·취소 첨부를 확인하세요.");
        }

        @Test
        void 고른_공고문의_번호나_이름이_추출한_것과_다르면_보류한다() {
            Announcement announcement = original();
            AnnouncementAttachment other = attachment(announcement, 8L, NOTICE_NAME, AttachmentType.ANNOUNCEMENT);
            AnnouncementAttachment renamed = attachment(announcement, NOTICE_ID, "바뀐이름.pdf",
                    AttachmentType.ANNOUNCEMENT);

            assertHeld(() -> check(announcement).verifyNotice(List.of(other), Optional.of(other), false, NOTICE_NAME),
                    "공고문 첨부가 변경되었습니다.");
            assertHeld(() -> check(announcement).verifyNotice(List.of(renamed), Optional.of(renamed), false,
                    NOTICE_NAME), "공고문 첨부가 변경되었습니다.");
        }

        @Test
        void LH_공고에_공고문이_여럿이면_보류한다() {
            Announcement announcement = original();
            AnnouncementAttachment notice = attachment(announcement, NOTICE_ID, NOTICE_NAME, AttachmentType.ANNOUNCEMENT);

            assertHeld(() -> check(announcement).verifyNotice(List.of(notice), Optional.of(notice), true, NOTICE_NAME),
                    "공고문 PDF가 여럿입니다. 고른 공고문에 없는 단지가 있는지 확인하세요.");
        }

        @Test
        void LH가_아닌_공고는_공고문이_여럿이어도_통과한다() {
            Announcement announcement = AnnouncementFixture.announcement().provider(AgencyCode.SH).build();
            AnnouncementAttachment notice = attachment(announcement, NOTICE_ID, NOTICE_NAME, AttachmentType.ANNOUNCEMENT);

            assertThatCode(() -> check(announcement).verifyNotice(List.of(notice), Optional.of(notice), true,
                    NOTICE_NAME)).doesNotThrowAnyException();
        }
    }

    @Nested
    class 접수_마감과_공개 {

        @Test
        void 접수_마감일이_오늘이면_통과하고_지났으면_보류한다() {
            AutoPublicationCheck check = check(original());
            LocalDate today = LocalDate.of(2026, 10, 20);

            assertThatCode(() -> check.verifyApplicationOpen(today, today)).doesNotThrowAnyException();
            assertHeld(() -> check.verifyApplicationOpen(today.minusDays(1), today), "접수가 마감되었습니다.");
        }

        @Test
        void 미공개_공고는_미리보기가_공개해야_통과한다() {
            AutoPublicationCheck check = check(unpublished());

            assertThatCode(() -> check.verifyPublishable(true)).doesNotThrowAnyException();
            assertHeld(() -> check.verifyPublishable(false), "공고를 공개할 수 없습니다.");
        }

        @Test
        void 이미_공개된_공고는_미리보기가_공개하지_않아도_통과한다() {
            assertThatCode(() -> check(original()).verifyPublishable(false)).doesNotThrowAnyException();
        }
    }

    @Nested
    class 기본정보_변경 {

        @Test
        void 기존_값이_비었거나_분류하지_못한_유형이면_채운다() {
            AutoPublicationCheck check = check(original());

            assertThatCode(() -> check.verifyFieldChanges(List.of(new FieldChange("name", true, null),
                    new FieldChange("rentalType", false, "ETC"), new FieldChange("recruitmentType", false, "ETC"))))
                    .doesNotThrowAnyException();
        }

        @Test
        void 기존_값이_있으면_보류한다() {
            assertHeld(() -> check(original()).verifyFieldChanges(
                    List.of(new FieldChange("rentalType", false, "NATIONAL_RENTAL"))), "기존 값과 PDF가 다릅니다: rentalType");
        }

        @Test
        void 유형이_아닌_항목은_기타여도_기존_값으로_본다() {
            assertHeld(() -> check(original()).verifyFieldChanges(List.of(new FieldChange("name", false, "ETC"))),
                    "기존 값과 PDF가 다릅니다: name");
        }

        @Test
        void 글자가_아닌_기존_값은_비지_않았으면_보류한다() {
            assertHeld(() -> check(original()).verifyFieldChanges(List.of(new FieldChange("receptionPlaces", false,
                    null))), "기존 값과 PDF가 다릅니다: receptionPlaces");
        }

        @Test
        void 원공고의_접수_발표_날짜는_기존_값이_있어도_바꾼다() {
            assertThatCode(() -> check(original()).verifyFieldChanges(List.of(
                    new FieldChange("applicationStartDate", false, "2026-10-10"),
                    new FieldChange("applicationEndDate", false, "2026-10-20"),
                    new FieldChange("winnerAnnouncementDate", false, "2026-11-30")))).doesNotThrowAnyException();
        }

        @Test
        void 정정공고의_날짜는_기존_값이_있으면_보류한다() {
            assertHeld(() -> check(correction()).verifyFieldChanges(
                    List.of(new FieldChange("applicationEndDate", false, "2026-10-20"))),
                    "기존 값과 PDF가 다릅니다: applicationEndDate");
        }

        @Test
        void 원공고의_공고일은_날짜라도_기존_값이_있으면_보류한다() {
            assertHeld(() -> check(original()).verifyFieldChanges(
                    List.of(new FieldChange("postedDate", false, "2026-10-01"))), "기존 값과 PDF가 다릅니다: postedDate");
        }
    }

    @Nested
    class 신청자격 {

        @Test
        void 정정공고의_공고일이_공고문과_다르면_기준일_확인_사유를_내고_기존_신청자격은_묻지_않는다() {
            AtomicBoolean asked = new AtomicBoolean();

            String blocker = check(correction()).eligibilityBlocker("2026-09-30", true, () -> asked.getAndSet(true));

            assertThat(blocker).isEqualTo("정정공고의 공고일이 공고문의 모집공고일과 다릅니다. 신청자격 기준일을 확인하세요.");
            assertThat(asked).isFalse();
        }

        @Test
        void 신청자격을_추출하지_못했으면_그_사유를_낸다() {
            assertThat(check(original()).eligibilityBlocker(null, false, () -> false))
                    .isEqualTo("신청자격을 추출하지 못했습니다. 신청자격을 확인하세요.");
        }

        @Test
        void 기존_신청자격_검토본이_있으면_그_사유를_낸다() {
            assertThat(check(original()).eligibilityBlocker("2026-10-01", true, () -> true))
                    .isEqualTo("기존 신청자격 검토본이 있습니다.");
        }

        @Test
        void 막을_사유가_없으면_null이다() {
            assertThat(check(original()).eligibilityBlocker("2026-10-01", true, () -> false)).isNull();
        }

        @Test
        void 미공개_공고는_신청자격을_함께_공개하지_못하면_그_사유로_보류한다() {
            assertHeld(() -> check(unpublished()).verifyEligibility("기존 신청자격 검토본이 있습니다."),
                    "기존 신청자격 검토본이 있습니다.");
        }

        @Test
        void 이미_공개된_공고나_사유가_없는_공고는_통과한다() {
            assertThatCode(() -> check(original()).verifyEligibility("기존 신청자격 검토본이 있습니다."))
                    .doesNotThrowAnyException();
            assertThatCode(() -> check(unpublished()).verifyEligibility(null)).doesNotThrowAnyException();
        }
    }

    @Nested
    class 공고문_공급표 {

        @Test
        void 신청_종료_발표가_이_순서가_아니면_보류하고_같은_날은_통과한다() {
            LocalDate day = LocalDate.of(2026, 10, 10);
            assertHeld(() -> AutoPublicationCheck.verifyScheduleOrder(day, day.minusDays(1), day),
                    "신청·발표 날짜 순서를 확인하세요.");
            assertHeld(() -> AutoPublicationCheck.verifyScheduleOrder(day, day, day.minusDays(1)),
                    "신청·발표 날짜 순서를 확인하세요.");
            assertThatCode(() -> AutoPublicationCheck.verifyScheduleOrder(day, day, day)).doesNotThrowAnyException();
        }

        @Test
        void 확정했거나_주택형이_있는_공급표는_보류한다() {
            assertHeld(() -> AutoPublicationCheck.verifySupplySheetEmpty(true, false),
                    "기존 공급표가 있어 교체·삭제 검토가 필요합니다.");
            assertHeld(() -> AutoPublicationCheck.verifySupplySheetEmpty(false, true),
                    "기존 공급표가 있어 교체·삭제 검토가 필요합니다.");
            assertThatCode(() -> AutoPublicationCheck.verifySupplySheetEmpty(false, false)).doesNotThrowAnyException();
        }

        @Test
        void 주택형은_하나로만_정해지고_앞_주택형이_고른_것은_다시_고르지_않는다() {
            Set<Long> taken = new HashSet<>();

            assertThat(AutoPublicationCheck.pickHousingType(List.of(3L), taken, false, "가람", "26A")).isEqualTo(3L);
            assertHeld(() -> AutoPublicationCheck.pickHousingType(List.of(3L), taken, false, "가람", "26B"),
                    "주택형·전용면적 연결 확인: 가람 26B");
            assertHeld(() -> AutoPublicationCheck.pickHousingType(List.of(4L, 5L), taken, false, "가람", "36"),
                    "주택형·전용면적 연결 확인: 가람 36");
            assertHeld(() -> AutoPublicationCheck.pickHousingType(List.of(), taken, false, "가람", "46"),
                    "주택형·전용면적 연결 확인: 가람 46");
            assertHeld(() -> AutoPublicationCheck.pickHousingType(List.of(6L), taken, true, "가람", "59"),
                    "여러 세부 주택타입의 연결을 확인하세요: 59");
        }

        @Test
        void 새_단지의_주택형은_전용면적이_있고_세부_주택타입이_하나일_때만_만든다() {
            BigDecimal area = new BigDecimal("36.5");

            assertThatCode(() -> AutoPublicationCheck.verifyNewHousingType(new HashSet<>(), area, false, "가람", "36A"))
                    .doesNotThrowAnyException();
            assertThatCode(() -> AutoPublicationCheck.verifyNewHousingType(new HashSet<>(), area, false, "가람",
                    "36A (고령자)")).doesNotThrowAnyException();
            assertHeld(() -> AutoPublicationCheck.verifyNewHousingType(new HashSet<>(), null, false, "가람", "36A"),
                    "주택형·전용면적 연결 확인: 가람 36A");
            assertHeld(() -> AutoPublicationCheck.verifyNewHousingType(new HashSet<>(), BigDecimal.ZERO, false, "가람",
                    "36A"), "주택형·전용면적 연결 확인: 가람 36A");
            assertHeld(() -> AutoPublicationCheck.verifyNewHousingType(new HashSet<>(), area, true, "가람", "36A"),
                    "여러 세부 주택타입의 연결을 확인하세요: 36A");
        }

        @ParameterizedTest
        @ValueSource(strings = {"26A·26B", "26A/26B", "26A, 26B", "26Aㆍ26B", "26A 26B"})
        void 새_단지의_주택형_이름을_이어_적었으면_몇_개를_만들지_사람이_본다(String joined) {
            assertHeld(() -> AutoPublicationCheck.verifyNewHousingType(new HashSet<>(), new BigDecimal("26.5"), false,
                    "가람", joined), "여러 세부 주택타입의 연결을 확인하세요: " + joined);
        }

        @Test
        void 새_단지에_같은_이름의_주택형이_되풀이되면_만들지_않고_다른_단지의_같은_이름은_만든다() {
            Set<String> taken = new HashSet<>();
            BigDecimal area = new BigDecimal("36.5");
            AutoPublicationCheck.verifyNewHousingType(taken, area, false, "가람", "36A");

            assertThatCode(() -> AutoPublicationCheck.verifyNewHousingType(taken, area, false, "나래", "36A"))
                    .doesNotThrowAnyException();
            assertHeld(() -> AutoPublicationCheck.verifyNewHousingType(taken, area, false, "가람", "36A(청년)"),
                    "주택형·전용면적 연결 확인: 가람 36A(청년)");
        }

        @Test
        void 공고문_단지는_모두_이름이_있고_겹치지_않으며_하나로_정해져야_한다() {
            NoticeComplex linked = new NoticeComplex("가람", true, null);

            assertHeld(() -> AutoPublicationCheck.verifyComplexes(List.of("나래", "다온"), List.of(linked)),
                    "공고문에는 있는데 공급표에 없는 단지가 있습니다: 나래, 다온");
            assertHeld(() -> AutoPublicationCheck.verifyComplexes(List.of(), List.of(new NoticeComplex(null, true, null))),
                    "정본 공고 단지 이름을 알 수 없습니다. 공급표에 단지명이 없고 공고문 개요에서도 찾지 못했습니다.");
            assertHeld(() -> AutoPublicationCheck.verifyComplexes(List.of(), List.of(linked, linked)),
                    "공고문 단지 이름이 겹칩니다. 단지를 확인하세요.");
            assertHeld(() -> AutoPublicationCheck.verifyComplexes(List.of(), List.of(linked,
                    new NoticeComplex("나래", false, "후보 단지가 여럿입니다"),
                    new NoticeComplex("다온", false, "주소가 없습니다"))),
                    "나래: 후보 단지가 여럿입니다 / 다온: 주소가 없습니다");
            assertThatCode(() -> AutoPublicationCheck.verifyComplexes(List.of(), List.of(linked)))
                    .doesNotThrowAnyException();
        }
    }
}

package com.toadzip.backend.announcement.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.TestInstants;
import com.toadzip.backend.announcement.exception.InvalidAnnouncementRequestException;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class AnnouncementRevisionLinkTest {

    private static final SourceKey CONFIRMED_PREVIOUS = SourceKey.of(AgencyCode.LH, "confirmed-previous");
    private static final SourceKey CONFIRMED_CORRECTION = SourceKey.of(AgencyCode.LH, "confirmed-correction");
    private static final String EVIDENCE_URL = "https://apply.lh.or.kr/notice.pdf";

    @Test
    void 자기를_거쳐_이어진_공고를_이전_공고로_이으면_순환이라_거부하고_연결을_바꾸지_않는다() {
        Announcement first = revision(1L, "P1");
        Announcement second = revision(2L, "P2");
        Announcement third = revision(3L, "P3");
        assertThat(second.linkRevision(first, AnnouncementPublicationType.CORRECTION)).isTrue();
        assertThat(third.linkRevision(second, AnnouncementPublicationType.CORRECTION)).isTrue();

        assertThatThrownBy(() -> first.linkRevision(third, AnnouncementPublicationType.CORRECTION))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(first.getPreviousAnnouncement()).isNull();
        assertThat(first.getStatus()).isEqualTo(AnnouncementPublicationType.ORIGINAL);
    }

    @Test
    void 이미_저장된_순환이_있어도_후손_확인이_끝난다() {
        Announcement first = revision(1L, "P1");
        Announcement second = revision(2L, "P2");
        ReflectionTestUtils.setField(first, "previousAnnouncement", second);
        ReflectionTestUtils.setField(second, "previousAnnouncement", first);

        assertThat(first.descendsFrom(revision(9L, "P9"))).isFalse();
        assertThat(first.descendsFrom(second)).isTrue();
    }

    @Test
    void 관리자_확인도_자기를_거쳐_이어진_공고를_이전_공고로_이으면_순환이라_거부하고_두_공고를_바꾸지_않는다() {
        Announcement first = revision(1L, "P1");
        Announcement second = revision(2L, "P2");
        Announcement third = revision(3L, "P3");
        second.linkRevision(first, AnnouncementPublicationType.CORRECTION);
        third.linkRevision(second, AnnouncementPublicationType.CORRECTION);

        assertThatThrownBy(() -> confirmRevision(first, third))
                .isInstanceOf(InvalidAnnouncementRequestException.class);
        assertNotConfirmed(first, third);
        assertThat(first.getPreviousAnnouncement()).isNull();
        assertThat(first.getStatus()).isEqualTo(AnnouncementPublicationType.ORIGINAL);
    }

    @Test
    void 취소공고는_확인한_정정공고로도_이전_공고로도_잇지_않는다() {
        Announcement original = revision(1L, "P1");
        Announcement cancellation = revision(2L, "P2");
        cancellation.linkRevision(original, AnnouncementPublicationType.CANCELLATION);
        Announcement correction = revision(3L, "P3");

        assertThatThrownBy(() -> confirmRevision(cancellation, original))
                .isInstanceOf(InvalidAnnouncementRequestException.class);
        assertThatThrownBy(() -> confirmRevision(correction, cancellation))
                .isInstanceOf(InvalidAnnouncementRequestException.class);

        assertNotConfirmed(cancellation, original);
        assertThat(cancellation.getStatus()).isEqualTo(AnnouncementPublicationType.CANCELLATION);
        assertNotConfirmed(correction, cancellation);
        assertThat(correction.getPreviousAnnouncement()).isNull();
        assertThat(correction.getStatus()).isEqualTo(AnnouncementPublicationType.ORIGINAL);
    }

    @Test
    void 다른_이전_공고에_이어진_정정공고는_다른_공고의_정정공고로_확인하지_않는다() {
        Announcement linkedPrevious = revision(1L, "P1");
        Announcement correction = revision(2L, "P2");
        correction.linkRevision(linkedPrevious, AnnouncementPublicationType.CORRECTION);
        Announcement other = revision(3L, "P3");

        assertThatThrownBy(() -> confirmRevision(correction, other))
                .isInstanceOf(InvalidAnnouncementRequestException.class);
        assertNotConfirmed(correction, other);
        assertThat(correction.getPreviousAnnouncement()).isSameAs(linkedPrevious);
    }

    @Test
    void 이미_이어진_이전_공고는_공식_근거로_다시_확인할_수_있다() {
        Announcement previous = revision(1L, "P1");
        Announcement correction = revision(2L, "P2");
        correction.linkRevision(previous, AnnouncementPublicationType.CORRECTION);

        confirmRevision(correction, previous);

        assertThat(correction.getPreviousAnnouncement()).isSameAs(previous);
        assertThat(correction.getRevisionEvidenceUrl()).isEqualTo(EVIDENCE_URL);
        assertThat(correction.followedSource()).isEqualTo(CONFIRMED_CORRECTION);
        assertThat(previous.followedSource()).isEqualTo(CONFIRMED_PREVIOUS);
    }

    @Test
    void 휴지통에_있는_취소공고는_휴지통_오류가_아니라_이을_수_없는_요청으로_거절한다() {
        Announcement original = revision(1L, "P1");
        Announcement trashedCancellation = revision(2L, "P2");
        trashedCancellation.linkRevision(original, AnnouncementPublicationType.CANCELLATION);
        trashedCancellation.moveToTrash(TestInstants.FIXED_NOW);

        assertThatThrownBy(() -> confirmRevision(trashedCancellation, original))
                .isInstanceOf(InvalidAnnouncementRequestException.class);
    }

    private static void confirmRevision(Announcement correction, Announcement previous) {
        correction.confirmSourceRevision(previous, CONFIRMED_PREVIOUS, CONFIRMED_CORRECTION, EVIDENCE_URL, "공식 정정 확인");
    }

    /** 거절한 확인은 두 공고가 따르는 원천과 근거를 남기지 않는다. */
    private static void assertNotConfirmed(Announcement correction, Announcement previous) {
        assertThat(correction.getRevisionEvidenceUrl()).isNull();
        assertThat(correction.followedSource()).isNotEqualTo(CONFIRMED_CORRECTION);
        assertThat(previous.followedSource()).isNotEqualTo(CONFIRMED_PREVIOUS);
    }

    private Announcement revision(long id, String panId) {
        Announcement announcement = Announcement.createFromSource(SourceKey.of(AgencyCode.LH, panId), AgencyCode.LH,
                new AgencyAnnouncementSnapshot("[정정공고] 동탄 행복주택 입주자 모집", LocalDate.of(2026, 11, 1),
                        "https://apply.lh.or.kr/" + panId, RentalType.HAPPY_HOUSING, RecruitmentType.NEW,
                        new AgencyAnnouncementSnapshot.Schedule(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 5),
                                LocalDate.of(2026, 11, 20)), null, List.of()));
        ReflectionTestUtils.setField(announcement, "id", id);
        return announcement;
    }
}

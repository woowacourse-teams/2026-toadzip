package com.toadzip.backend.announcement.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class AnnouncementRevisionLinkTest {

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

package com.toadzip.backend.announcement.query.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.toadzip.backend.announcement.schedule.domain.ApplicationStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AnnouncementListPhaseTest {

    @Test
    void 모집_중_탭에_보이면_접수마감_탭은_보지_않는다() {
        List<Set<ApplicationStatus>> asked = new ArrayList<>();

        AnnouncementListPhase phase = AnnouncementListPhase.firstListed(statuses -> asked.add(statuses));

        assertEquals(AnnouncementListPhase.RECRUITING, phase);
        assertEquals(List.of(Set.of(ApplicationStatus.BEFORE_APPLICATION, ApplicationStatus.APPLYING)), asked);
    }

    @Test
    void 모집_중_탭에_없고_접수마감_탭에_보이면_접수마감이다() {
        AnnouncementListPhase phase = AnnouncementListPhase.firstListed(
                statuses -> statuses.equals(Set.of(ApplicationStatus.CLOSED)));

        assertEquals(AnnouncementListPhase.CLOSED, phase);
    }

    @Test
    void 어느_탭에도_없으면_NONE이다() {
        assertEquals(AnnouncementListPhase.NONE, AnnouncementListPhase.firstListed(statuses -> false));
    }

    @Test
    void 조건부_접수는_모집_중_탭_상태에_들지_않는다() {
        List<Set<ApplicationStatus>> asked = new ArrayList<>();

        AnnouncementListPhase.firstListed(statuses -> {
            asked.add(statuses);
            return false;
        });

        assertEquals(List.of(Set.of(ApplicationStatus.BEFORE_APPLICATION, ApplicationStatus.APPLYING),
                Set.of(ApplicationStatus.CLOSED)), asked);
    }
}

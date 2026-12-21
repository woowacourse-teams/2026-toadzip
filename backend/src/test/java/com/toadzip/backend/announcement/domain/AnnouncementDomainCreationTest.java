package com.toadzip.backend.announcement.domain;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.schedule.domain.AnnouncementSchedule;
import com.toadzip.backend.announcement.schedule.domain.ScheduleType;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.domain.HousingType;
import com.toadzip.backend.housing.domain.RentalType;
import java.lang.reflect.Method;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AnnouncementDomainCreationTest {

    @ParameterizedTest
    @EnumSource(
            value = AnnouncementPublicationType.class,
            names = {"CORRECTION", "CANCELLATION"}
    )
    void 정정과_취소공고는_이전공고없이_생성할_수_없다(AnnouncementPublicationType publicationType) {
        assertThrows(
                IllegalArgumentException.class,
                () -> createAnnouncement(publicationType, null)
        );
    }

    @Test
    void 원공고는_이전공고를_참조할_수_없다() {
        assertThrows(
                IllegalArgumentException.class,
                () -> createAnnouncement(AnnouncementPublicationType.ORIGINAL, new Announcement())
        );
    }

    @Test
    void 공고_접수처를_생성한다() {
        Method createMethod = findCreateMethod(
                ReceptionPlace.class,
                String.class,
                ReceptionMethod.class,
                String.class,
                String.class,
                String.class
        );

        ReceptionPlace receptionPlace = invoke(
                createMethod,
                "LH 청약센터",
                ReceptionMethod.ONLINE,
                null,
                "1600-1004",
                "https://apply.lh.or.kr"
        );

        assertEquals("LH 청약센터", receptionPlace.getName());
        assertEquals(ReceptionMethod.ONLINE, receptionPlace.getMethod());
        assertNull(receptionPlace.getAddress());
        assertEquals("1600-1004", receptionPlace.getContact());
        assertEquals("https://apply.lh.or.kr", receptionPlace.getUrl());
    }

    private Announcement createAnnouncement(
            AnnouncementPublicationType publicationType,
            Announcement previousAnnouncement
    ) {
        return Announcement.create(
                "ADMIN_ENTRY-source-announcement-id",
                null,
                previousAnnouncement,
                "행복주택 모집공고",
                publicationType,
                RentalType.HAPPY_HOUSING,
                RecruitmentType.NEW,
                AgencyCode.LH,
                LocalDate.of(2026, 8, 1),
                LocalDate.of(2026, 8, 10),
                LocalDate.of(2026, 8, 14),
                LocalDate.of(2026, 9, 1),
                "https://example.com/announcements/1",
                null,
                0L,
                List.of(ReceptionPlace.create(
                        "LH 청약센터",
                        ReceptionMethod.ONLINE,
                        null,
                        "1600-1004",
                        "https://apply.lh.or.kr"
                ))
        );
    }

    @Test
    void 원공고와_정정공고를_각각_생성한다() {
        Announcement previousAnnouncement = new Announcement();
        ReceptionPlace receptionPlace = new ReceptionPlace();
        LocalDate postedDate = LocalDate.of(2026, 8, 1);
        LocalDate applicationStartDate = LocalDate.of(2026, 8, 10);
        LocalDate applicationEndDate = LocalDate.of(2026, 8, 14);
        LocalDate winnerAnnouncementDate = LocalDate.of(2026, 9, 1);
        Method createMethod = findCreateMethod(
                Announcement.class,
                String.class,
                String.class,
                Announcement.class,
                String.class,
                AnnouncementPublicationType.class,
                RentalType.class,
                RecruitmentType.class,
                AgencyCode.class,
                LocalDate.class,
                LocalDate.class,
                LocalDate.class,
                LocalDate.class,
                String.class,
                String.class,
                long.class,
                List.class
        );

        Announcement announcement = invoke(
                createMethod,
                "ADMIN_ENTRY-source-announcement-id-2",
                "ADMIN_ENTRY-source-announcement-id-1",
                previousAnnouncement,
                "행복주택 정정 모집공고",
                AnnouncementPublicationType.CORRECTION,
                RentalType.HAPPY_HOUSING,
                RecruitmentType.NEW,
                AgencyCode.LH,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                winnerAnnouncementDate,
                "https://example.com/announcements/2",
                "접수일 변경",
                100L,
                List.of(receptionPlace)
        );

        assertEquals("ADMIN_ENTRY-source-announcement-id-2", announcement.getSourceAnnouncementIdentifier());
        assertEquals("ADMIN_ENTRY-source-announcement-id-1", announcement.getPreviousSourceAnnouncementIdentifier());
        assertEquals(previousAnnouncement, announcement.getPreviousAnnouncement());
        assertEquals("행복주택 정정 모집공고", announcement.getName());
        assertEquals(AnnouncementPublicationType.CORRECTION, announcement.getStatus());
        assertEquals(RentalType.HAPPY_HOUSING, announcement.getSupplyType());
        assertEquals(RecruitmentType.NEW, announcement.getRecruitmentType());
        assertEquals(AgencyCode.LH, announcement.getProvider());
        assertEquals(postedDate, announcement.getPostedDate());
        assertEquals(applicationStartDate, announcement.getApplicationStartDate());
        assertEquals(applicationEndDate, announcement.getApplicationEndDate());
        assertEquals(winnerAnnouncementDate, announcement.getWinnerAnnouncementDate());
        assertEquals("https://example.com/announcements/2", announcement.getOriginalUrl());
        assertEquals("접수일 변경", announcement.getCorrectionCancellationReason());
        assertEquals(100L, announcement.getViewCount());
        assertEquals(List.of(receptionPlace), announcement.getReceptionPlaces());
    }

    @Test
    void 공고_일정을_생성한다() {
        Announcement announcement = new Announcement();
        LocalDateTime startAt = LocalDateTime.of(2026, 8, 10, 10, 0);
        LocalDateTime endAt = LocalDateTime.of(2026, 8, 14, 17, 0);
        Method createMethod = findCreateMethod(
                AnnouncementSchedule.class,
                Announcement.class,
                ScheduleType.class,
                String.class,
                LocalDateTime.class,
                LocalDateTime.class,
                int.class
        );

        AnnouncementSchedule schedule = invoke(
                createMethod,
                announcement,
                ScheduleType.APPLICATION,
                "인터넷 접수",
                startAt,
                endAt,
                1
        );

        assertEquals(announcement, schedule.getAnnouncement());
        assertEquals(ScheduleType.APPLICATION, schedule.getScheduleType());
        assertEquals("인터넷 접수", schedule.getName());
        assertEquals(startAt, schedule.getStartAt());
        assertEquals(endAt, schedule.getEndAt());
        assertEquals(1, schedule.getDisplayOrder());
    }

    @Test
    void 공고_첨부파일을_생성한다() {
        Announcement announcement = new Announcement();
        Method createMethod = findCreateMethod(
                AnnouncementAttachment.class,
                Announcement.class,
                String.class,
                AttachmentType.class,
                String.class,
                int.class
        );

        AnnouncementAttachment attachment = invoke(
                createMethod,
                announcement,
                "모집공고문.pdf",
                AttachmentType.ANNOUNCEMENT,
                "https://example.com/files/announcement.pdf",
                1
        );

        assertEquals(announcement, attachment.getAnnouncement());
        assertEquals("모집공고문.pdf", attachment.getFileName());
        assertEquals(AttachmentType.ANNOUNCEMENT, attachment.getFileType());
        assertEquals("https://example.com/files/announcement.pdf", attachment.getFileUrl());
        assertEquals(1, attachment.getDisplayOrder());
    }

    private Method findCreateMethod(Class<?> type, Class<?>... parameterTypes) {
        return assertDoesNotThrow(() -> type.getDeclaredMethod("create", parameterTypes));
    }

    @SuppressWarnings("unchecked")
    private <T> T invoke(Method method, Object... arguments) {
        return assertDoesNotThrow(() -> (T) method.invoke(null, arguments));
    }
}

package com.toadzip.backend.announcement.fixture;

import static com.toadzip.backend.TestInstants.FIXED_NOW;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.ReceptionPlace;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.domain.SourceKey;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 테스트용 공고를 만든다. 필요한 값만 바꾸고 나머지는 기본값을 쓴다. 휴지통·관리자 수정·정본 확정·미확정 같은 상태는 컬럼을 직접 고치지 않고
 * 공고 도메인 메서드로 만든다. 그래서 공고의 상태 표현이 바뀌어도 이 클래스만 고치면 된다.
 */
public final class AnnouncementFixture {

    private static final AtomicLong SEQUENCE = new AtomicLong();

    private String sourceAnnouncementIdentifier = "ADMIN_ENTRY-ANNOUNCEMENT-fixture-" + SEQUENCE.incrementAndGet();
    private String previousSourceAnnouncementIdentifier;
    private Announcement previousAnnouncement;
    private String name = "테스트 공고";
    private AnnouncementPublicationType status = AnnouncementPublicationType.ORIGINAL;
    private RentalType supplyType = RentalType.NATIONAL_RENTAL;
    private RecruitmentType recruitmentType = RecruitmentType.NEW;
    private AgencyCode provider = AgencyCode.LH;
    private LocalDate postedDate = LocalDate.of(2026, 10, 1);
    private LocalDate applicationStartDate = LocalDate.of(2026, 10, 10);
    private LocalDate applicationEndDate = LocalDate.of(2026, 10, 20);
    private LocalDate winnerAnnouncementDate = LocalDate.of(2026, 11, 30);
    private String originalUrl = "https://apply.lh.or.kr/fixture";
    private String correctionCancellationReason;
    private long viewCount;
    private BigDecimal actualCompetitionRate;
    private BigDecimal predictedCompetitionRate;
    private List<ReceptionPlace> receptionPlaces = List.of();
    private boolean unconfirmed;
    private boolean adminRevised;
    private boolean applicationPeriodConfirmed;
    private boolean supplyConfirmed;
    private boolean trashed;

    private AnnouncementFixture() {
    }

    public static AnnouncementFixture announcement() {
        return new AnnouncementFixture();
    }

    public AnnouncementFixture sourceAnnouncementIdentifier(String value) {
        sourceAnnouncementIdentifier = value;
        return this;
    }

    /** 원공고에 이어진 정정·취소공고로 만든다. */
    public AnnouncementFixture revisionOf(Announcement previous, String previousSourceIdentifier,
            AnnouncementPublicationType revisionType) {
        previousAnnouncement = previous;
        previousSourceAnnouncementIdentifier = previousSourceIdentifier;
        status = revisionType;
        return this;
    }

    /** 원공고를 찾지 못한 정정·취소공고처럼 이전 공고 연결 없이 상태만 정한다. */
    public AnnouncementFixture status(AnnouncementPublicationType value) {
        status = value;
        return this;
    }

    public AnnouncementFixture previousSourceAnnouncementIdentifier(String value) {
        previousSourceAnnouncementIdentifier = value;
        return this;
    }

    public AnnouncementFixture name(String value) {
        name = value;
        return this;
    }

    public AnnouncementFixture supplyType(RentalType value) {
        supplyType = value;
        return this;
    }

    public AnnouncementFixture recruitmentType(RecruitmentType value) {
        recruitmentType = value;
        return this;
    }

    public AnnouncementFixture provider(AgencyCode value) {
        provider = value;
        return this;
    }

    public AnnouncementFixture postedDate(LocalDate value) {
        postedDate = value;
        return this;
    }

    public AnnouncementFixture applicationPeriod(LocalDate start, LocalDate end) {
        applicationStartDate = start;
        applicationEndDate = end;
        return this;
    }

    public AnnouncementFixture winnerAnnouncementDate(LocalDate value) {
        winnerAnnouncementDate = value;
        return this;
    }

    public AnnouncementFixture originalUrl(String value) {
        originalUrl = value;
        return this;
    }

    public AnnouncementFixture correctionCancellationReason(String value) {
        correctionCancellationReason = value;
        return this;
    }

    public AnnouncementFixture viewCount(long value) {
        viewCount = value;
        return this;
    }

    public AnnouncementFixture actualCompetitionRate(BigDecimal value) {
        actualCompetitionRate = value;
        return this;
    }

    public AnnouncementFixture predictedCompetitionRate(BigDecimal value) {
        predictedCompetitionRate = value;
        return this;
    }

    public AnnouncementFixture receptionPlaces(List<ReceptionPlace> value) {
        receptionPlaces = List.copyOf(value);
        return this;
    }

    /**
     * SH·GH 게시판처럼 미확정으로 들어온 공고로 만든다. 일정과 공급유형은 기관 원천이 채우는 경로로 넣고, 모집유형은 비운다. 일정을 null로
     * 두면 일정 없는 미확정 공고가 된다.
     */
    public AnnouncementFixture unconfirmed() {
        unconfirmed = true;
        return this;
    }

    /** 관리자가 지금 값 그대로 기본정보를 저장한 공고로 만든다. */
    public AnnouncementFixture adminRevised() {
        adminRevised = true;
        return this;
    }

    /** 관리자가 지금 접수 기간을 그대로 확인한 공고로 만든다. */
    public AnnouncementFixture applicationPeriodConfirmed() {
        applicationPeriodConfirmed = true;
        return this;
    }

    /** 공고문 공급표(정본)를 확정한 공고로 만든다. */
    public AnnouncementFixture supplyConfirmed() {
        supplyConfirmed = true;
        return this;
    }

    public AnnouncementFixture trashed() {
        trashed = true;
        return this;
    }

    private Announcement initialAnnouncement() {
        if (unconfirmed) {
            return unconfirmedAnnouncement();
        }
        return publishedAnnouncement();
    }

    public Announcement build() {
        Announcement announcement = initialAnnouncement();
        if (adminRevised) {
            announcement.reviseByAdmin(publishedAnnouncement(), FIXED_NOW);
        }
        if (applicationPeriodConfirmed) {
            announcement.confirmApplicationPeriod(applicationStartDate, applicationEndDate);
        }
        if (supplyConfirmed) {
            announcement.confirmSupply(FIXED_NOW);
        }
        if (trashed) {
            announcement.moveToTrash(FIXED_NOW);
        }
        return announcement;
    }

    /** 공고가 LH 공고 정제가 이어받는 LH 원천 공고가 되게 LH 공고 ID를 붙인다(관리자 정정 확인 없이 원천 연결만 맞춘다). */
    public static Announcement followLh(Announcement announcement, String panId) {
        ReflectionTestUtils.setField(announcement, "followedSourceKey", SourceKey.lh(panId).value());
        return announcement;
    }

    private Announcement unconfirmedAnnouncement() {
        Announcement announcement = Announcement.createUnconfirmed(sourceAnnouncementIdentifier, name, provider,
                postedDate, originalUrl);
        announcement.observeSource(new AgencyAnnouncementSnapshot(null, null, null, supplyType, null,
                new AgencyAnnouncementSnapshot.Schedule(applicationStartDate, applicationEndDate, winnerAnnouncementDate),
                null));
        return announcement;
    }

    private Announcement publishedAnnouncement() {
        return Announcement.create(
                sourceAnnouncementIdentifier,
                previousSourceAnnouncementIdentifier,
                previousAnnouncement,
                name,
                status,
                supplyType,
                recruitmentType,
                provider,
                postedDate,
                applicationStartDate,
                applicationEndDate,
                winnerAnnouncementDate,
                originalUrl,
                correctionCancellationReason,
                viewCount,
                actualCompetitionRate,
                predictedCompetitionRate,
                receptionPlaces
        );
    }
}

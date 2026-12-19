package com.toadzip.backend.announcement.fixture;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 이미 저장된 공고(정제가 만든 공고 등)의 상태를 도메인 메서드로 바꾼다. 컬럼을 SQL로 직접 고치면 공고의 상태 표현이 바뀔 때 테스트가 함께 깨지고,
 * 도메인 규칙(휴지통 공고는 원천 검토를 켜지 않음 등)을 건너뛴 상태가 생긴다.
 */
public final class AnnouncementStateChanges {

    private final AnnouncementRepository announcements;
    private final TransactionTemplate transactions;

    public AnnouncementStateChanges(AnnouncementRepository announcements, TransactionTemplate transactions) {
        this.announcements = announcements;
        this.transactions = transactions;
    }

    public void apply(long announcementId, Consumer<Announcement> change) {
        transactions.executeWithoutResult(status -> change.accept(announcements.findById(announcementId)
                .orElseThrow(() -> new IllegalArgumentException("공고가 없습니다: " + announcementId))));
    }

    /**
     * 관리자가 기본정보를 저장한 것처럼 만든다(관리자 수정 공고). 지금 값에서 {@code change}가 바꾼 값만 다르므로, 원천과 무엇이 달라졌는지
     * 테스트가 정한다. 관리자 저장은 모든 필수 값을 요구하므로 미확정 공고의 빈 값(일정·공급유형·모집유형)은 픽스처 기본값으로 채운다.
     */
    public static Consumer<Announcement> revisedByAdmin(UnaryOperator<AnnouncementFixture> change) {
        return announcement -> {
            AnnouncementFixture incoming = AnnouncementFixture.announcement()
                    .sourceAnnouncementIdentifier(announcement.getSourceAnnouncementIdentifier())
                    .name(announcement.getName())
                    .provider(announcement.getProvider())
                    .postedDate(announcement.getPostedDate())
                    .originalUrl(announcement.getOriginalUrl())
                    .correctionCancellationReason(announcement.getCorrectionCancellationReason())
                    .viewCount(announcement.getViewCount())
                    .receptionPlaces(announcement.getReceptionPlaces());
            if (announcement.getPreviousAnnouncement() != null) {
                incoming.revisionOf(announcement.getPreviousAnnouncement(),
                        announcement.getPreviousSourceAnnouncementIdentifier(), announcement.getStatus());
            }
            if (announcement.getSupplyType() != null) {
                incoming.supplyType(announcement.getSupplyType());
            }
            if (announcement.getRecruitmentType() != null) {
                incoming.recruitmentType(announcement.getRecruitmentType());
            }
            if (announcement.getApplicationStartDate() != null) {
                incoming.applicationPeriod(announcement.getApplicationStartDate(),
                        announcement.getApplicationEndDate());
            }
            if (announcement.getWinnerAnnouncementDate() != null) {
                incoming.winnerAnnouncementDate(announcement.getWinnerAnnouncementDate());
            }
            announcement.reviseByAdmin(change.apply(incoming).basics(), FIXED_NOW);
        };
    }

    /** 관리자가 지금 접수 기간을 그대로 확인한 것처럼 만든다. */
    public static void confirmCurrentApplicationPeriod(Announcement announcement) {
        announcement.confirmApplicationPeriod(announcement.getApplicationStartDate(),
                announcement.getApplicationEndDate(), FIXED_NOW);
    }

    public void applyBySource(String sourceAnnouncementIdentifier, Consumer<Announcement> change) {
        transactions.executeWithoutResult(status -> change.accept(announcements
                .findBySourceAnnouncementIdentifier(sourceAnnouncementIdentifier)
                .orElseThrow(() -> new IllegalArgumentException("공고가 없습니다: " + sourceAnnouncementIdentifier))));
    }
}

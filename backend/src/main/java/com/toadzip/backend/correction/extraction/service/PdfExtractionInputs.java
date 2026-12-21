package com.toadzip.backend.correction.extraction.service;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.automation.configuration.AnnouncementAutomationProperties;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.Publication;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.PublicationMode;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** PDF 추출 작업에 담을 입력 스냅숏(공고의 임대유형과 자동 공개 판정용 수집값)을 만든다. */
@Component
class PdfExtractionInputs {
    private final AnnouncementRepository announcements;
    private final PublicationMode mode;

    PdfExtractionInputs(AnnouncementRepository announcements,
            AnnouncementAutomationProperties properties) {
        this.announcements = announcements;
        this.mode = properties.pdfPublication().mode();
    }

    @Transactional(readOnly = true)
    PdfExtractionInput read(long announcementId) {
        return announcements.findById(announcementId)
                .map(announcement -> new PdfExtractionInput(announcement.getSupplyType(), null))
                .orElseGet(() -> new PdfExtractionInput(null, null));
    }

    @Transactional(readOnly = true)
    PdfExtractionInput readBatch(long announcementId, long attachmentId) {
        var announcement = announcements.findById(announcementId).orElseThrow();
        return new PdfExtractionInput(announcement.getSupplyType(), publication(announcement, attachmentId));
    }

    /** 자동 공개를 껐거나 공급을 이미 확정한 공고는 자동 공개 대상이 아니라 스냅숏을 담지 않는다. */
    private Publication publication(Announcement announcement, long attachmentId) {
        if (mode == PublicationMode.OFF || announcement.isSupplyConfirmed()) {
            return null;
        }
        return new Publication(attachmentId, announcement.getVersion(), announcement.getName(), mode,
                announcement.getSupplyType(), announcement.getRecruitmentType(),
                announcement.getApplicationStartDate(), announcement.getApplicationEndDate(),
                announcement.getWinnerAnnouncementDate());
    }
}

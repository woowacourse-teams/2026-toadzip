package com.toadzip.backend.correction.publication.domain;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.Publication;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * 추출한 공고문 하나로 공고를 자동 공개(이미 공개된 공고는 공급표 확정)해도 되는지 판정한다. 판정은 공고·첨부·작업실을 읽는 사이사이에
 * 일어나므로 서비스가 읽은 값을 단계마다 넘기고, 걸리면 검수함에 보일 사유로 {@link PublicationHold}를 던진다.
 */
public final class AutoPublicationCheck {
    /**
     * 접수 시작·종료일과 당첨자 발표일. 수집한 날짜가 있어도 공고문 날짜로 바꾼다. 워커는 공고문 날짜가 수집한 날짜와 다르면 그 날짜가
     * 그 절차의 날짜인지 원문에 물어 확인한 것만 통과시킨다(ai-worker/contract/README.md).
     */
    private static final Set<String> PDF_DATES = Set.of("applicationStartDate", "applicationEndDate",
            "winnerAnnouncementDate");
    /** 수집한 값이 '기타'면 아직 분류하지 못한 것으로 보는 기본정보 항목과 그 값. */
    private static final Map<String, String> UNCLASSIFIED_TYPES = Map.of(
            "rentalType", RentalType.ETC.name(), "recruitmentType", RecruitmentType.ETC.name());

    private final Announcement announcement;
    private final Publication extracted;

    /** extracted는 추출 작업을 넣을 때 남긴 공고 스냅숏(공고 버전과 고른 첨부)이다. */
    public AutoPublicationCheck(Announcement announcement, Publication extracted) {
        this.announcement = announcement;
        this.extracted = extracted;
    }

    /**
     * 공고문 보정이 바꾸는 기본정보 항목 하나와 그 항목의 기존 값. previousEmpty는 기존 값이 없거나 빈 목록인지, previousText는 기존
     * 값이 글자일 때 그 글자(아니면 null)다.
     */
    public record FieldChange(String field, boolean previousEmpty, String previousText) { }

    /** 이 작업이 공고의 최신 추출이고, 공고가 추출할 때의 버전 그대로이며 자동 공개가 허용된 공고인지 본다. */
    public void verifyUnchanged(boolean latestExtraction) {
        hold(latestExtraction && announcement.getVersion() == extracted.announcementVersion()
                && allowsAutoPublication(), "공고·원천이 변경되었거나 이미 검토 중입니다.");
    }

    /**
     * 자동 공개가 공고문으로 값을 정해도 되는 공고다. 사람이 값을 정하지 않았고(관리자 수정·정본 확정 없음) 휴지통이 아니며, 확인할 원천
     * 변경이 없고 취소공고가 아니어야 한다. 이미 공개된 공고도 이 조건이면 자동 확정한다.
     */
    private boolean allowsAutoPublication() {
        return !announcement.isAdminModified() && !announcement.isSupplyConfirmed() && !announcement.isAdminDeleted()
                && !announcement.isSourceReviewRequired()
                && announcement.getStatus() != AnnouncementPublicationType.CANCELLATION;
    }

    /**
     * 공고일은 수집한 값을 그대로 둔다. 원공고인데 공고문의 모집공고일이 수집한 공고일과 다르면 다른 공고의 공고문일 수 있어 보류한다.
     * 정정공고는 수집한 공고일이 정정을 낸 날이라 공고문의 모집공고일과 다를 수 있고, 공고문에 모집공고일이 없으면 견줄 값이 없다.
     */
    public void verifyPostedDate(String pdfPostedDate) {
        hold(isCorrection() || samePostedDate(pdfPostedDate), "수집한 공고일과 PDF 모집공고일이 다릅니다.");
    }

    /**
     * 트랜잭션 밖에서 받은 첨부가 지금도 이 공고의 공고문인지 본다. preferred는 지금 첨부 중 고른 공고문, severalNotices는 요약본을
     * 뺀 공고문 종류 PDF가 둘 이상인지, extractedFileName은 추출한 파일 이름이다.
     * 정정공고는 정정 내용을 반영한 공고문을 다시 내므로 그 공고문으로 판정한다(사용자 결정: "정정도 자동으로"). 정정 내역 문서는
     * 정정공고의 공고문 PDF를 고른 경우에만 넘긴다. 원공고에 붙은 정정 문서와 취소 문서는 검수로 보낸다.
     * LH가 단지마다 공고문을 따로 붙인 공고는 고른 PDF 하나에 없는 단지가 빠진 채 공개될 수 있어 운영자가 확인한다. SH·GH는
     * 접수결과표까지 모든 첨부가 공고문 종류로 들어와 이 조건이 늘 참이 되므로 여기서 막지 않는다.
     */
    public void verifyNotice(List<AnnouncementAttachment> files, Optional<AnnouncementAttachment> preferred,
            boolean severalNotices, String extractedFileName) {
        AnnouncementAttachment pdf = preferred.orElseThrow(() -> new PublicationHold("공고문 첨부가 변경되었습니다."));
        boolean correctedNotice = isCorrection() && pdf.getFileType() == AttachmentType.ANNOUNCEMENT;
        hold(files.stream().noneMatch(file -> file.getFileType() == AttachmentType.CANCELLATION
                || file.getFileType() == AttachmentType.CORRECTION && !correctedNotice), "정정·취소 첨부를 확인하세요.");
        hold(pdf.getId() == extracted.attachmentId() && pdf.getFileName().equals(extractedFileName),
                "공고문 첨부가 변경되었습니다.");
        hold(announcement.getProvider() != AgencyCode.LH || !severalNotices,
                "공고문 PDF가 여럿입니다. 고른 공고문에 없는 단지가 있는지 확인하세요.");
    }

    public void verifyApplicationOpen(LocalDate applicationEndDate, LocalDate today) {
        hold(!applicationEndDate.isBefore(today), "접수가 마감되었습니다.");
    }

    /** 보정 미리보기가 공고를 공개하거나 이미 공개된 공고여야 한다. */
    public void verifyPublishable(boolean previewPublishes) {
        hold(previewPublishes || announcement.isPublished(), "공고를 공개할 수 없습니다.");
    }

    /**
     * 자동 보정은 비어 있는 값만 채우고 이미 있는 값은 바꾸지 않는다. 수집한 유형 '기타'는 기관 분류에 맞는 유형이 없었다는 뜻이라
     * 빈 값처럼 워커가 원문으로 확인한 유형으로 바꾼다. 원공고의 접수·발표 날짜({@link #PDF_DATES})는 이 규칙을 따르지 않는다.
     * 정정공고는 공고일로 같은 공고문인지 견주지 못한다. 원공고문을 다시 붙인 정정공고면 공고문의 옛 날짜가 기관이 정정한 날짜를 덮게
     * 되므로, 정정공고의 날짜는 다른 기본정보처럼 비어 있을 때만 채우고 다르면 보류한다.
     */
    public void verifyFieldChanges(List<FieldChange> changes) {
        for (FieldChange change : changes) {
            hold(!isCorrection() && PDF_DATES.contains(change.field()) || fillsEmpty(change),
                    "기존 값과 PDF가 다릅니다: " + change.field());
        }
    }

    /**
     * 신청자격을 공고와 함께 공개할 수 없는 사유. 없으면 null이다. 신청자격의 나이·기간은 공고의 공고일로 계산한다. 정정공고는 수집한
     * 공고일이 정정을 낸 날이라 공고문의 모집공고일과 다르면 기준일이 어긋나므로 사람이 기준일을 확인하게 남긴다. 운영자가 만든
     * 신청자격은 자동으로 바꾸지 않는다. hasExistingRules는 앞 사유가 없을 때만 묻는다.
     */
    public String eligibilityBlocker(String pdfPostedDate, boolean eligibilityExtracted,
            BooleanSupplier hasExistingRules) {
        if (!samePostedDate(pdfPostedDate)) {
            return "정정공고의 공고일이 공고문의 모집공고일과 다릅니다. 신청자격 기준일을 확인하세요.";
        }
        if (!eligibilityExtracted) {
            return "신청자격을 추출하지 못했습니다. 신청자격을 확인하세요.";
        }
        if (hasExistingRules.getAsBoolean()) {
            return "기존 신청자격 검토본이 있습니다.";
        }
        return null;
    }

    /**
     * 함께 공개할 수 없는 미공개 공고는 공고도 보류해, 운영자가 보정을 적용할 때 함께 공개한다(공고 보정이 보류된 공고와 같은 규칙).
     * 이미 공개된 공고는 공급표를 확정하고 신청자격만 검수로 남긴다.
     */
    public void verifyEligibility(String blocker) {
        hold(blocker == null || announcement.isPublished(), blocker);
    }

    private boolean isCorrection() {
        return announcement.getStatus() == AnnouncementPublicationType.CORRECTION;
    }

    private boolean samePostedDate(String pdfPostedDate) {
        return pdfPostedDate == null || pdfPostedDate.equals(String.valueOf(announcement.getPostedDate()));
    }

    private static boolean fillsEmpty(FieldChange change) {
        if (change.previousEmpty()) {
            return true;
        }
        String unclassified = UNCLASSIFIED_TYPES.get(change.field());
        return unclassified != null && unclassified.equals(change.previousText());
    }

    private static void hold(boolean ok, String reason) {
        if (!ok) {
            throw new PublicationHold(reason);
        }
    }
}

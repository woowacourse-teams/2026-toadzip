package com.toadzip.backend.correction.extraction.service;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.repository.AnnouncementSearchRepository;
import com.toadzip.backend.correction.automation.configuration.AnnouncementAutomationProperties;
import com.toadzip.backend.correction.automation.service.AutoRunSettingService;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJob;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJobStatus;
import com.toadzip.backend.correction.extraction.exception.InvalidAnnouncementPdfException;
import com.toadzip.backend.correction.extraction.exception.PdfExtractionInProgressException;
import com.toadzip.backend.correction.extraction.repository.PdfExtractionJobRepository;
import com.toadzip.backend.global.config.SchedulingConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 마감 전 공고 중 공고문 PDF가 있는데 추출한 적이 없는 공고에 서버 추출 작업(BATCH)을 넣는다. 결과는 자동 공개 모드
 * (PdfPublicationScheduler)에 따라 자동 공개되거나 관리자 검토 뒤에 반영된다. 켜짐 여부는 매 주기
 * {@link AutoRunSettingService}에서 읽어, 관리자가 운영 중에 끄면 다음 주기부터 넣지 않는다. 유료 호출이 한꺼번에
 * 몰리지 않고 마감(40분) 안에 끝나도록 진행 중인 서버 작업 수를 제한한다.
 * 공고마다 한 번만 넣는다. 실패한 작업은 다시 넣지 않고 운영 홈의 '추출 실패'로 관리자에게 맡긴다.
 */
@Slf4j
@Component
public class PdfAutoExtractionScheduler {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    public static final Set<PdfExtractionJobStatus> ACTIVE = EnumSet.of(
            PdfExtractionJobStatus.PENDING, PdfExtractionJobStatus.RUNNING, PdfExtractionJobStatus.RETRY);
    /** 처리 단계 식(AnnouncementProcessingStageSql)의 PDF 첨부 기준과 같다. */
    private static final Pattern PDF = Pattern.compile("\\.pdf($|[\\s?])", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOTICE_NAME = Pattern.compile("공고문|모집공고");
    /** 한 번에 살펴볼 후보 수. 받을 수 없는 첨부를 건너뛰고도 빈자리를 채울 만큼 읽는다. */
    private static final int CANDIDATE_LIMIT = 50;
    /** 기관 서버가 잠깐 응답하지 않은 실패. 다음 주기에 다시 받는다. */
    public static final Set<AttachmentUnavailableException.Reason> RETRYABLE = EnumSet.of(
            AttachmentUnavailableException.Reason.UPSTREAM_FAILURE, AttachmentUnavailableException.Reason.BUSY);

    private final AnnouncementPdfExtractionService extractions;
    private final AutoRunSettingService settings;
    private final PdfExtractionJobRepository jobs;
    private final AnnouncementSearchRepository announcements;
    private final AnnouncementAttachmentRepository attachments;
    private final Clock clock;
    private final int maxInFlight;
    /** 첨부가 PDF가 아니거나 없어 다시 시도해도 같은 공고. 서버를 다시 띄우면 한 번 더 본다. */
    private final Set<Long> unavailable = ConcurrentHashMap.newKeySet();

    public PdfAutoExtractionScheduler(
            AnnouncementPdfExtractionService extractions,
            AutoRunSettingService settings,
            PdfExtractionJobRepository jobs,
            AnnouncementSearchRepository announcements,
            AnnouncementAttachmentRepository attachments,
            Clock clock,
            AnnouncementAutomationProperties properties
    ) {
        int maxInFlight = properties.pdfAutoExtraction().maxInFlight();
        if (maxInFlight <= 0) {
            throw new IllegalArgumentException("announcement.pdf-auto-extraction.max-in-flight는 1 이상이어야 합니다.");
        }
        this.extractions = extractions;
        this.settings = settings;
        this.jobs = jobs;
        this.announcements = announcements;
        this.attachments = attachments;
        this.clock = clock;
        this.maxInFlight = maxInFlight;
    }

    @Scheduled(
            fixedDelayString = "${announcement.pdf-auto-extraction.check-interval}",
            initialDelayString = "${announcement.pdf-auto-extraction.initial-delay}",
            scheduler = SchedulingConfig.AUTO_RUN_SCHEDULER
    )
    public void enqueueDue() {
        if (!settings.enabled()) {
            return;
        }
        long room = maxInFlight - jobs.countByKindAndRequestSourceAndStatusIn(
                PdfExtractionJob.KIND, PdfExtractionJob.BATCH, ACTIVE);
        if (room <= 0) {
            return;
        }
        List<Long> candidates = announcements.findOpenNotExtracted(LocalDate.ofInstant(clock.instant(), SEOUL),
                Set.copyOf(unavailable), CANDIDATE_LIMIT);
        Map<Long, List<AnnouncementAttachment>> byAnnouncement = attachments.findAllByAnnouncementIdIn(candidates)
                .stream()
                .collect(Collectors.groupingBy(attachment -> attachment.getAnnouncement().getId()));
        long started = 0;
        for (Long announcementId : candidates) {
            if (started >= room) {
                return;
            }
            Optional<AnnouncementAttachment> pdf = preferredPdf(byAnnouncement.getOrDefault(announcementId, List.of()));
            if (pdf.isPresent() && enqueue(announcementId, pdf.get())) {
                started++;
            }
        }
    }

    /**
     * PDF 보정 화면(extractionApi.ts preferredPdf)과 같은 순서로 고른다: 공고문 종류 중 이름에 공고문·모집공고가 든 본 공고문, 공고문
     * 종류인 본 공고문, 공고문 종류인 요약본, 이름에 공고문·모집공고가 든 첨부, 첫 PDF. SH는 접수결과표까지 모든 첨부가 공고문 종류로
     * 들어와 이름을 먼저 보고, 요약본은 본 공고문보다 내용이 적어 뒤로 둔다.
     */
    public static Optional<AnnouncementAttachment> preferredPdf(List<AnnouncementAttachment> attachments) {
        List<AnnouncementAttachment> pdfs = pdfs(attachments);
        List<AnnouncementAttachment> notices = pdfs.stream()
                .filter(attachment -> attachment.getFileType() == AttachmentType.ANNOUNCEMENT)
                .toList();
        return notices.stream().filter(attachment -> noticeName(attachment) && !summary(attachment)).findFirst()
                .or(() -> notices.stream().filter(attachment -> !summary(attachment)).findFirst())
                .or(() -> notices.stream().findFirst())
                .or(() -> pdfs.stream().filter(PdfAutoExtractionScheduler::noticeName).findFirst())
                .or(() -> pdfs.stream().findFirst());
    }

    /** 요약본을 뺀 공고문 종류 PDF가 둘 이상이다. LH가 단지마다 공고문을 따로 붙인 공고로, 하나만 읽으면 나머지 단지가 빠진다. */
    public static boolean hasSeveralNotices(List<AnnouncementAttachment> attachments) {
        return pdfs(attachments).stream()
                .filter(attachment -> attachment.getFileType() == AttachmentType.ANNOUNCEMENT && !summary(attachment))
                .count() > 1;
    }

    private static List<AnnouncementAttachment> pdfs(List<AnnouncementAttachment> attachments) {
        return attachments.stream().filter(attachment -> PDF.matcher(attachment.getFileName()).find()).toList();
    }

    private static boolean noticeName(AnnouncementAttachment attachment) {
        return NOTICE_NAME.matcher(attachment.getFileName()).find();
    }

    private static boolean summary(AnnouncementAttachment attachment) {
        return attachment.getFileName().contains("요약");
    }

    private boolean enqueue(long announcementId, AnnouncementAttachment attachment) {
        try {
            extractions.requestBatch(announcementId, attachment.getId());
            return true;
        }
        catch (PdfExtractionInProgressException exception) {
            return false;
        }
        catch (AttachmentUnavailableException exception) {
            if (!RETRYABLE.contains(exception.reason())) {
                unavailable.add(announcementId);
            }
            log.warn("event=announcement.pdf_extraction.batch_skipped announcementId={} attachmentId={} reason={}",
                    announcementId, attachment.getId(), exception.reason());
            return false;
        }
        catch (InvalidAnnouncementPdfException exception) {
            unavailable.add(announcementId);
            log.warn("event=announcement.pdf_extraction.batch_skipped announcementId={} attachmentId={} reason=INVALID_PDF",
                    announcementId, attachment.getId());
            return false;
        }
    }
}

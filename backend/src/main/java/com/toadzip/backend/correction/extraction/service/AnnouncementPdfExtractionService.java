package com.toadzip.backend.correction.extraction.service;

import com.toadzip.backend.announcement.attachment.domain.TemporaryAttachment;
import com.toadzip.backend.announcement.attachment.dto.AttachmentContent;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.attachment.service.AnnouncementAttachmentService;
import com.toadzip.backend.announcement.exception.AnnouncementNotFoundException;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJob;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJobStatus;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJobView;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionQueue;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionSource;
import com.toadzip.backend.correction.extraction.dto.AnnouncementPdfExtraction;
import com.toadzip.backend.correction.extraction.dto.PdfExtractionJobResponse;
import com.toadzip.backend.correction.extraction.dto.SavedAnnouncementPdfExtraction;
import com.toadzip.backend.correction.extraction.exception.InvalidAnnouncementPdfException;
import com.toadzip.backend.correction.extraction.exception.PdfExtractionInProgressException;
import com.toadzip.backend.correction.extraction.exception.PdfExtractionJobNotFoundException;
import com.toadzip.backend.correction.extraction.repository.PdfExtractionJobRepository;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * 공고문 PDF 추출을 작업(ai_jobs)으로 넣고 상태와 결과를 읽는다. 추출은 Python AI 워커가 하고, 공고 데이터에는 반영하지 않는다.
 * 같은 공고에 진행 중 작업이 있으면 새로 넣지 않아 유료 호출이 겹치지 않게 한다.
 */
@Slf4j
@Service
public class AnnouncementPdfExtractionService {
    public static final long MAX_PDF_BYTES = 30L * 1024 * 1024;
    private static final Set<PdfExtractionJobStatus> ACTIVE = EnumSet.of(
            PdfExtractionJobStatus.PENDING, PdfExtractionJobStatus.RUNNING, PdfExtractionJobStatus.RETRY);
    private static final String ACTIVE_JOB_INDEX = "ux_ai_jobs_active";
    /** 워커의 마감(ai-worker worker.DEADLINE)과 같다. 워커가 멈춰도 오래된 작업이 끝나지 않은 채 새 추출을 막지 않게 한다. */
    static final Duration DEADLINE = Duration.ofMinutes(40);
    static final String DEADLINE_EXCEEDED_CODE = "DEADLINE_EXCEEDED";
    static final String DEADLINE_EXCEEDED_MESSAGE = "요청한 지 오래되어 작업을 끝냈습니다. 다시 요청해 주세요.";
    static final String CANCELLED_CODE = "CANCELLED_BY_ADMIN";
    static final String CANCELLED_MESSAGE = "관리자가 추출을 취소했습니다. 다시 요청할 수 있습니다.";
    static final String REPLACED_CODE = "REPLACED_BY_ADMIN";
    static final String REPLACED_MESSAGE = "관리자가 다른 PDF로 추출을 요청해 서버 추출을 끝냈습니다.";

    private final AnnouncementRepository announcements;
    private final PdfExtractionJobRepository jobs;
    private final PdfExtractionInputs inputs;
    private final AnnouncementAttachmentService attachments;
    private final PdfExtractionQueueService queue;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AnnouncementPdfExtractionService(
            AnnouncementRepository announcements,
            PdfExtractionJobRepository jobs,
            PdfExtractionInputs inputs,
            AnnouncementAttachmentService attachments,
            PdfExtractionQueueService queue,
            ObjectMapper objectMapper,
            Clock clock
    ) {
        this.announcements = announcements;
        this.jobs = jobs;
        this.inputs = inputs;
        this.attachments = attachments;
        this.queue = queue;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public PdfExtractionJobResponse request(long announcementId, String admin, String fileName, byte[] pdf) {
        requireAnnouncement(announcementId);
        AnnouncementPdfDocument.requireReadable(pdf);
        failOverdue(announcementId);
        PdfExtractionSource source = PdfExtractionSource.of(fileName, pdf);
        makeWayForAdmin(announcementId, admin, source.sha256());
        requireNoActiveJob(announcementId);
        PdfExtractionInput input = inputs.read(announcementId);
        PdfExtractionJob saved = save(PdfExtractionJob.requestedByAdmin(announcementId, admin, source,
                objectMapper.writeValueAsString(input), clock.instant()));
        log.info("event=announcement.pdf_extraction.requested announcementId={} jobId={}", announcementId,
                saved.getId());
        return response(PdfExtractionJobView.of(saved));
    }

    /**
     * 공고 첨부 PDF를 서버가 받아 작업을 넣는다. 진행 중 관리자 작업이 있으면 내려받지 않는다. 진행 중 서버 작업은 PDF 해시로 같은
     * PDF인지 가려야 하므로 내려받은 뒤 request에서 처리한다.
     */
    public PdfExtractionJobResponse requestAttachment(long announcementId, String admin, long attachmentId) {
        requireAnnouncement(announcementId);
        failOverdue(announcementId);
        if (jobs.existsByKindAndAnnouncementIdAndRequestSourceAndStatusIn(PdfExtractionJob.KIND, announcementId,
                PdfExtractionJob.ADMIN, ACTIVE)) {
            throw new PdfExtractionInProgressException();
        }
        AttachmentContent content = attachments.readForAdmin(announcementId, attachmentId);
        return request(announcementId, admin, content.fileName(), bytesOf(content.file()));
    }

    /**
     * 서버가 스스로 공고 첨부 PDF의 추출 작업(BATCH)을 넣는다. 결과는 관리자가 PDF 보정 화면에서 검토해 적용할 때만 반영된다.
     * 진행 중 작업이 있으면 내려받지 않고 예외로 알린다.
     */
    public long requestBatch(long announcementId, long attachmentId) {
        requireAnnouncement(announcementId);
        failOverdue(announcementId);
        requireNoActiveJob(announcementId);
        PdfExtractionInput input = inputs.readBatch(announcementId, attachmentId);
        AttachmentContent content = attachments.readForAdmin(announcementId, attachmentId);
        byte[] pdf = bytesOf(content.file());
        AnnouncementPdfDocument.requireReadable(pdf);
        PdfExtractionJob saved = save(PdfExtractionJob.requestedByBatch(announcementId,
                PdfExtractionSource.of(content.fileName(), pdf), objectMapper.writeValueAsString(input),
                clock.instant()));
        log.info("event=announcement.pdf_extraction.batch_requested announcementId={} jobId={} attachmentId={}",
                announcementId, saved.getId(), attachmentId);
        return saved.getId();
    }

    public static byte[] bytesOf(TemporaryAttachment file) {
        try (file) {
            if (file.size() > MAX_PDF_BYTES) {
                throw new InvalidAnnouncementPdfException("공고문 PDF는 30MB 이하만 추출할 수 있습니다.");
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream((int) file.size());
            file.transferTo(bytes);
            return bytes.toByteArray();
        }
        catch (IOException exception) {
            throw new AttachmentUnavailableException(AttachmentUnavailableException.Reason.UPSTREAM_FAILURE);
        }
    }

    public PdfExtractionJobResponse job(long announcementId, long jobId) {
        requireAnnouncement(announcementId);
        failOverdue(announcementId);
        return jobs.findView(PdfExtractionJob.KIND, announcementId, jobId)
                .map(this::response)
                .orElseThrow(PdfExtractionJobNotFoundException::new);
    }

    /** 진행 중인 작업. 없으면 null이다. */
    public PdfExtractionJobResponse active(long announcementId) {
        requireAnnouncement(announcementId);
        failOverdue(announcementId);
        return jobs.findViewsByStatusIn(PdfExtractionJob.KIND, announcementId, ACTIVE, Limit.of(1)).stream()
                .findFirst()
                .map(this::response)
                .orElse(null);
    }

    /**
     * 관리자가 진행 중인 추출을 끝낸다. 워커가 작업을 가져가지 않아도 운영자가 기다림을 멈추고 다시 요청할 수 있게 한다.
     * 이미 끝난 작업은 그대로 두고 현재 상태를 돌려준다.
     */
    public PdfExtractionJobResponse cancel(long announcementId, long jobId) {
        requireAnnouncement(announcementId);
        if (jobs.failActive(PdfExtractionJob.KIND, announcementId, jobId, ACTIVE, PdfExtractionJobStatus.FAILED,
                CANCELLED_CODE, CANCELLED_MESSAGE, clock.instant()) > 0) {
            log.info("event=announcement.pdf_extraction.cancelled announcementId={} jobId={}", announcementId, jobId);
        }
        return job(announcementId, jobId);
    }

    /** 가장 최근에 성공한 추출 결과. 없으면 null이다. */
    public SavedAnnouncementPdfExtraction latest(long announcementId) {
        requireAnnouncement(announcementId);
        return jobs.findLatestViews(PdfExtractionJob.KIND, announcementId, PdfExtractionJobStatus.SUCCEEDED,
                        Limit.of(1)).stream()
                .findFirst()
                .map(job -> new SavedAnnouncementPdfExtraction(job.fileName(), job.pdfSha256(), job.completedAt(),
                        extraction(job)))
                .orElse(null);
    }

    // 동시에 들어온 두 요청은 진행 중 작업 unique index가 하나만 받는다. 다른 제약 위반은 그대로 올린다.
    private PdfExtractionJob save(PdfExtractionJob job) {
        try {
            return jobs.saveAndFlush(job);
        }
        catch (DataIntegrityViolationException exception) {
            if (violates(exception, ACTIVE_JOB_INDEX)) {
                throw new PdfExtractionInProgressException();
            }
            throw exception;
        }
    }

    private static boolean violates(Throwable exception, String constraint) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && constraint.equalsIgnoreCase(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }

    /** 넣은 지 마감이 지난 진행 중 작업을 실패로 끝낸다. 워커가 돌면 워커가 먼저 끝내므로 0행이다. */
    private void failOverdue(long announcementId) {
        Instant now = clock.instant();
        int overdue = jobs.failActiveCreatedBefore(PdfExtractionJob.KIND, announcementId, now.minus(DEADLINE), ACTIVE,
                PdfExtractionJobStatus.FAILED, DEADLINE_EXCEEDED_CODE, DEADLINE_EXCEEDED_MESSAGE, now);
        if (overdue > 0) {
            log.warn("event=announcement.pdf_extraction.overdue announcementId={} jobs={}", announcementId, overdue);
        }
    }

    /**
     * 관리자 요청이 서버 작업(BATCH)에 막히지 않게 한다. 같은 PDF의 기다리는 서버 작업은 관리자 작업으로 바꿔 먼저 처리되게 하고,
     * 관리자 화면은 진행 중 거절을 받아 그 작업에 이어 붙는다. 다른 PDF의 서버 작업은 처리 중이어도 끝내 관리자 작업을 바로 넣게 한다.
     */
    private void makeWayForAdmin(long announcementId, String admin, String pdfSha256) {
        if (jobs.promoteWaitingBatchOfPdf(PdfExtractionJob.KIND, announcementId, pdfSha256, admin) > 0) {
            log.info("event=announcement.pdf_extraction.promoted announcementId={}", announcementId);
            return;
        }
        int replaced = jobs.failActiveBatchOfOtherPdf(PdfExtractionJob.KIND, announcementId, pdfSha256,
                PdfExtractionJob.BATCH, ACTIVE, PdfExtractionJobStatus.FAILED, REPLACED_CODE, REPLACED_MESSAGE,
                clock.instant());
        if (replaced > 0) {
            log.info("event=announcement.pdf_extraction.batch_replaced announcementId={} jobs={}", announcementId,
                    replaced);
        }
    }

    private void requireNoActiveJob(long announcementId) {
        if (jobs.existsByKindAndAnnouncementIdAndStatusIn(PdfExtractionJob.KIND, announcementId, ACTIVE)) {
            throw new PdfExtractionInProgressException();
        }
    }

    private void requireAnnouncement(long announcementId) {
        if (!announcements.existsById(announcementId)) {
            throw new AnnouncementNotFoundException();
        }
    }

    private PdfExtractionJobResponse response(PdfExtractionJobView job) {
        return new PdfExtractionJobResponse(job.id(), job.status().name(), job.fileName(), job.pdfSha256(),
                job.attempts(), job.createdAt(), job.completedAt(), failure(job), retryReason(job), extraction(job),
                queue(job));
    }

    private PdfExtractionJobResponse.Queue queue(PdfExtractionJobView job) {
        if (job.status() != PdfExtractionJobStatus.PENDING && job.status() != PdfExtractionJobStatus.RETRY) {
            return null;
        }
        PdfExtractionQueue.Position position = queue.position(job.id());
        if (position.estimatedWait() == null) {
            return new PdfExtractionJobResponse.Queue(position.ahead(), null);
        }
        return new PdfExtractionJobResponse.Queue(position.ahead(), position.estimatedWait().toSeconds());
    }

    private static PdfExtractionJobResponse.Failure failure(PdfExtractionJobView job) {
        if (job.status() != PdfExtractionJobStatus.FAILED) {
            return null;
        }
        return new PdfExtractionJobResponse.Failure(job.errorCode(), job.errorMessage());
    }

    private static PdfExtractionJobResponse.Failure retryReason(PdfExtractionJobView job) {
        if (job.status() != PdfExtractionJobStatus.RETRY || job.errorCode() == null) {
            return null;
        }
        return new PdfExtractionJobResponse.Failure(job.errorCode(), job.errorMessage());
    }

    private AnnouncementPdfExtraction extraction(PdfExtractionJobView job) {
        if (job.result() == null) {
            return null;
        }
        return objectMapper.readValue(job.result(), AnnouncementPdfExtraction.class);
    }
}

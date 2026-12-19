package com.toadzip.backend.correction.publication.service;

import static com.toadzip.backend.correction.publication.service.PublicationCorrection.require;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.dto.AttachmentContent;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.attachment.service.AnnouncementAttachmentService;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.domain.RecruitmentType;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Apply;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Change;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Preview;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Request;
import com.toadzip.backend.correction.apply.service.AnnouncementJsonCorrectionService;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.Publication;
import com.toadzip.backend.correction.publication.domain.AutoPublicationRule;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.PublicationMode;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJob;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionSource;
import com.toadzip.backend.correction.extraction.repository.PdfExtractionJobRepository;
import com.toadzip.backend.correction.extraction.service.AnnouncementPdfExtractionService;
import com.toadzip.backend.correction.extraction.service.PdfAutoExtractionScheduler;
import com.toadzip.backend.correction.publication.repository.PdfPublicationDecisions;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.DraftFromExtraction;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.ExtractionDraft;
import com.toadzip.backend.eligibility.exception.EligibilityConflictException;
import com.toadzip.backend.eligibility.service.EligibilityExtractionDraftService;
import com.toadzip.backend.eligibility.service.EligibilityRuleSetService;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import com.toadzip.backend.writeownership.service.WriteOwnershipService.Execution;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Service
public class PdfPublicationService {
    /**
     * 잠깐의 실패(기관 서버 무응답, DB 잠금 대기·직렬화 실패)로 판정하지 못한 작업을 다음 주기로 미루는 기간(작업 완료 시각 기준).
     * 넘기면 검수로 넘긴다. 미룬 작업이 계속 앞자리를 차지하면 뒤의 작업을 판정하지 못한다.
     */
    private static final Duration RETRY_WINDOW = Duration.ofHours(1);
    /**
     * 접수 시작·종료일과 당첨자 발표일. 수집한 날짜가 있어도 공고문 날짜로 바꾼다. 워커는 공고문 날짜가 수집한 날짜와 다르면 그 날짜가
     * 그 절차의 날짜인지 원문에 물어 확인한 것만 통과시킨다(ai-worker/contract/README.md).
     */
    private static final Set<String> PDF_DATES = Set.of("applicationStartDate", "applicationEndDate",
            "winnerAnnouncementDate");
    /** 수집한 값이 '기타'면 아직 분류하지 못한 것으로 보는 기본정보 항목과 그 값. */
    private static final Map<String, String> UNCLASSIFIED_TYPES = Map.of(
            "rentalType", RentalType.ETC.name(), "recruitmentType", RecruitmentType.ETC.name());

    private final PdfPublicationDecisions decisions;
    private final PdfExtractionJobRepository jobs;
    private final AnnouncementRepository announcements;
    private final AnnouncementAttachmentRepository attachments;
    private final AnnouncementAttachmentService documents;
    private final AnnouncementJsonCorrectionService corrections;
    private final PublicationCorrection proposals;
    private final EligibilityRuleSetService rules;
    private final EligibilityExtractionDraftService eligibility;
    private final ObjectMapper json;
    private final Validator validator;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final WriteOwnershipService ownership;

    PdfPublicationService(PdfPublicationDecisions decisions, PdfExtractionJobRepository jobs,
            AnnouncementRepository announcements, AnnouncementAttachmentRepository attachments,
            AnnouncementAttachmentService documents,
            AnnouncementJsonCorrectionService corrections, PublicationCorrection proposals,
            EligibilityRuleSetService rules, EligibilityExtractionDraftService eligibility, ObjectMapper json,
            Validator validator, Clock clock, PlatformTransactionManager transactionManager,
            WriteOwnershipService ownership) {
        this.decisions = decisions;
        this.jobs = jobs;
        this.announcements = announcements;
        this.attachments = attachments;
        this.documents = documents;
        this.corrections = corrections;
        this.proposals = proposals;
        this.rules = rules;
        this.eligibility = eligibility;
        this.json = json;
        this.validator = validator;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
        // 보정 서비스의 REPEATABLE_READ는 이미 열린 트랜잭션에 합류하면 적용되지 않으므로 판정 트랜잭션을 그 격리 수준으로 연다.
        // 판정 중에 다른 트랜잭션이 같은 행을 바꾸면 직렬화 실패가 나고, 그 작업은 다음 주기에 다시 판정한다.
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.ownership = ownership;
    }

    /**
     * 공고문을 기관 서버에서 다시 받는 동안에는 DB 트랜잭션, 공고 행 잠금, 수집 실행 소유권을 잡지 않는다. 공고를 읽고 쓰는 판정과
     * 적용만 소유권 안의 한 트랜잭션이다. 수집·정제가 돌고 있으면 판정하지 않고 WriteOwnershipUnavailableException을 던진다.
     */
    public void process(long jobId, PublicationMode mode) {
        PdfExtractionJob job = jobs.findById(jobId).orElseThrow();
        PdfExtractionInput input = json.readValue(job.getInput(), PdfExtractionInput.class);
        JsonNode tree = json.readTree(json.readTree(job.getResult()).required("json").asString());
        JsonNode review = tree.path("publicationReview");
        require(review.path("policy").asInt(0) == 1, "공개 판정이 없는 추출입니다.");
        List<String> reasons = PublicationCorrection.array(review, "reasons").stream().map(JsonNode::asString).toList();
        if (!reasons.isEmpty()) {
            decisions.record(jobId, "REVIEW", String.join("\n", reasons), null, null);
            return;
        }
        Optional<String> downloaded = downloadedSha256(job, input.publication().attachmentId());
        if (downloaded.isEmpty()) {
            return;
        }
        require(downloaded.get().equals(job.getPdfSha256()), "공고문 PDF 내용이 변경되었습니다.");
        try (var lease = acquireOwnership()) {
            try {
                transactions.executeWithoutResult(status -> decide(job, input, tree, mode, null));
            } catch (EligibilityUnavailable unavailable) {
                // 이미 공개된 공고라 신청자격을 만들지 못한 것만으로 공급표 확정까지 막지 않는다. 되돌린 판정을 신청자격 없이 다시 한다.
                log.warn("event=pdf.publication.eligibility_skipped jobId={}", jobId, unavailable);
                transactions.executeWithoutResult(status -> decide(job, input, tree, mode, unavailable.getMessage()));
            }
        }
    }

    /**
     * 소유권 잠금은 잠금용 DB 연결을 얻지 못한 실패를 IllegalStateException으로 감싸 던지고, 저장소 예외 변환이 이를 다시
     * InvalidDataAccessApiUsageException으로 바꾼다. 어느 쪽이든 다시 하면 풀릴 수 있는 실패라 다음 주기에 다시 판정하도록 일시
     * 오류로 바꾼다. 수집·정제가 돌고 있다는 WriteOwnershipUnavailableException만 그대로 올린다.
     */
    private Execution acquireOwnership() {
        try {
            return ownership.acquire();
        } catch (WriteOwnershipUnavailableException busy) {
            throw busy;
        } catch (RuntimeException unavailable) {
            throw new TransientDataAccessResourceException("수집 실행 소유권을 확인하지 못했습니다.", unavailable);
        }
    }

    /** 지금 첨부의 SHA-256. 잠깐의 실패라 다음 주기에 다시 받을 작업이면 비어 있다. */
    private Optional<String> downloadedSha256(PdfExtractionJob job, long attachmentId) {
        try {
            AttachmentContent content = documents.readForAdmin(job.getAnnouncementId(), attachmentId);
            byte[] pdf = AnnouncementPdfExtractionService.bytesOf(content.file());
            return Optional.of(PdfExtractionSource.of(content.fileName(), pdf).sha256());
        } catch (AttachmentUnavailableException unavailable) {
            if (!PdfAutoExtractionScheduler.RETRYABLE.contains(unavailable.reason()) || !withinRetryWindow(job)) {
                throw new PublicationHold("공고문 PDF를 다시 받지 못했습니다. 첨부를 확인하세요.", unavailable);
            }
            log.warn("event=pdf.publication.download_deferred jobId={} attachmentId={} reason={}",
                    job.getId(), attachmentId, unavailable.reason());
            return Optional.empty();
        }
    }

    /**
     * 잠금 대기 초과·교착·직렬화 실패·낙관적 잠금 충돌처럼 다시 하면 풀리는 DB 실패로 판정하지 못한 작업인지. 이런 작업은 결정을
     * 남기지 않고 다음 주기에 다시 판정한다. 재시도 기간을 넘긴 작업은 해당하지 않는다.
     */
    public boolean retriesNextCycle(long jobId, RuntimeException failure) {
        boolean momentary = failure instanceof TransientDataAccessException
                || failure instanceof RecoverableDataAccessException
                || failure instanceof CannotCreateTransactionException;
        if (!momentary) {
            return false;
        }
        try {
            return withinRetryWindow(jobs.findById(jobId).orElseThrow());
        } catch (DataAccessException | TransactionException unreachable) {
            // DB에 닿지 못해 재시도 기간을 확인할 수 없다. 결정도 기록할 수 없으니 미루고 남은 작업을 이어서 본다.
            log.warn("event=pdf.publication.retry_window_unknown jobId={}", jobId, unreachable);
            return true;
        }
    }

    private boolean withinRetryWindow(PdfExtractionJob job) {
        Duration sinceCompleted = Duration.between(job.getCompletedAt(), clock.instant());
        return sinceCompleted.compareTo(RETRY_WINDOW) <= 0;
    }

    /**
     * 신청자격은 공고와 한 트랜잭션에서 함께 공개한다. 아직 공개 전인 공고는 신청자격을 함께 공개할 수 없으면 공고도 보류한다. 이미 공개된
     * 공고는 보류해도 함께 공개되지 않으므로 공급표 확정은 진행하고 신청자격만 검수로 남긴다(사용자 결정: 확정은 진행).
     * eligibilitySkipped가 있으면 신청자격을 만들지 않고 그 사유로 남긴다. 이미 공개된 공고에서 신청자격 작성이 거절된 뒤 다시 판정할 때 쓴다.
     */
    private void decide(PdfExtractionJob job, PdfExtractionInput input, JsonNode tree, PublicationMode mode,
            String eligibilitySkipped) {
        long jobId = job.getId();
        if (!decisions.claim(jobId)) {
            return;
        }
        long id = job.getAnnouncementId();
        Publication snapshot = input.publication();
        Announcement announcement = announcements.findByIdForUpdate(id).orElseThrow();
        require(decisions.isLatest(jobId, id) && announcement.getVersion() == snapshot.announcementVersion()
                && AutoPublicationRule.allows(announcement),
                "공고·원천이 변경되었거나 이미 검토 중입니다.");
        // 공고문 날짜로 바꾼 접수·발표일은 기관 값과 다른 채로 남는다. 공고문으로 확인한 차이라 다음 정제가 원천 검토로 다시 알리지
        // 않게 지금 원천을 확인한 것으로 둔다. 보류되면 함께 되돌려진다. 작업실 스냅숏은 공고 버전을 담으므로, 작업실을 읽는
        // 도중에 이 변경이 반영되어 버전이 달라지지 않게 읽기 전에 반영해 둔다.
        if (mode == PublicationMode.APPLY && snapshot.mode() == mode) {
            announcement.acknowledgeSourceAsOfNotice();
            announcements.flush();
        }
        // 공고일은 수집한 값을 그대로 둔다. 원공고인데 공고문의 모집공고일이 수집한 공고일과 다르면 다른 공고의 공고문일 수 있어 보류한다.
        // 정정공고는 수집한 공고일이 정정을 낸 날이라 공고문의 모집공고일과 다를 수 있고, 공고문에 모집공고일이 없으면 견줄 값이 없다.
        String pdfPostedDate = tree.path("data").path("announcement").path("postedDate").asString(null);
        boolean correction = announcement.getStatus() == AnnouncementPublicationType.CORRECTION;
        boolean samePostedDate = pdfPostedDate == null
                || pdfPostedDate.equals(String.valueOf(announcement.getPostedDate()));
        require(correction || samePostedDate, "수집한 공고일과 PDF 모집공고일이 다릅니다.");
        List<AnnouncementAttachment> files = attachments.findAllByAnnouncementIdIn(List.of(id));
        // 트랜잭션 밖에서 받은 첨부가 지금도 이 공고의 공고문인지 본다.
        AnnouncementAttachment pdf = PdfAutoExtractionScheduler.preferredPdf(files)
                .orElseThrow(() -> new PublicationHold("공고문 첨부가 변경되었습니다."));
        // 정정공고는 정정 내용을 반영한 공고문을 다시 내므로 그 공고문으로 판정한다(사용자 결정: "정정도 자동으로").
        // 정정 내역 문서는 정정공고의 공고문 PDF를 고른 경우에만 넘긴다. 원공고에 붙은 정정 문서와 취소 문서는 검수로 보낸다.
        boolean correctedNotice = announcement.getStatus() == AnnouncementPublicationType.CORRECTION
                && pdf.getFileType() == AttachmentType.ANNOUNCEMENT;
        require(files.stream().noneMatch(file -> file.getFileType() == AttachmentType.CANCELLATION
                || file.getFileType() == AttachmentType.CORRECTION && !correctedNotice), "정정·취소 첨부를 확인하세요.");
        require(pdf.getId() == snapshot.attachmentId() && pdf.getFileName().equals(job.getFileName()),
                "공고문 첨부가 변경되었습니다.");
        // LH가 단지마다 공고문을 따로 붙인 공고는 고른 PDF 하나에 없는 단지가 빠진 채 공개될 수 있어 운영자가 확인한다. SH·GH는
        // 접수결과표까지 모든 첨부가 공고문 종류로 들어와 이 조건이 늘 참이 되므로 여기서 막지 않는다.
        require(announcement.getProvider() != AgencyCode.LH || !PdfAutoExtractionScheduler.hasSeveralNotices(files),
                "공고문 PDF가 여럿입니다. 고른 공고문에 없는 단지가 있는지 확인하세요.");
        Request request = proposals.prepare(corrections.workspace(id), tree,
                job.getCompletedAt().atOffset(ZoneOffset.UTC), jobId);
        require(validator.validate(request.correction()).isEmpty(), "공급표의 값·참조 형식을 확인하세요.");
        LocalDate today = LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul")));
        require(!request.document().announcement().applicationEndDate().isBefore(today), "접수가 마감되었습니다.");
        Preview preview = corrections.preview(id, request);
        boolean previouslyPublished = announcement.isPublished();
        require(preview.publishes() || previouslyPublished, "공고를 공개할 수 없습니다.");
        // 정정공고는 공고일로 같은 공고문인지 견주지 못한다. 원공고문을 다시 붙인 정정공고면 공고문의 옛 날짜가 기관이 정정한
        // 날짜를 덮게 되므로, 정정공고의 날짜는 다른 기본정보처럼 비어 있을 때만 채우고 다르면 보류한다.
        for (Change field : preview.fields()) {
            require(!correction && PDF_DATES.contains(field.field()) || fillsEmpty(field),
                    "기존 값과 PDF가 다릅니다: " + field.field());
        }
        // 함께 공개할 수 없는 미공개 공고는 공고도 보류해, 운영자가 보정을 적용할 때 함께 공개한다(공고 보정이 보류된 공고와 같은
        // 규칙). 원문으로 뜻을 확인하지 못한 요건은 목록으로 내릴 뿐 막지 않는다. 이미 공개된 공고는 공급표를 확정하고 신청자격만 검수로
        // 남긴다. 관리자 PDF 보정도 같은 규칙을 따른다(AnnouncementCorrectionApplyService).
        String eligibilityBlocker = eligibilitySkipped != null
                ? eligibilitySkipped
                : eligibilityBlocker(id, tree, samePostedDate);
        require(eligibilityBlocker == null || previouslyPublished, eligibilityBlocker);
        if (mode != PublicationMode.APPLY || snapshot.mode() != mode) {
            decisions.record(jobId, outcome(previouslyPublished, "WOULD_CONFIRM", "WOULD_PUBLISH"),
                    "공개 기준 통과 · 모의 판정", null, null);
            return;
        }
        corrections.apply(id, new Apply(request, preview.confirmationToken()), PdfPublicationScheduler.ACTOR);
        // 신청자격 작성은 공급대상과 공고 공개 상태를 DB에서 다시 읽으므로 적용한 공고를 먼저 반영한다.
        announcements.flush();
        if (eligibilityBlocker != null) {
            decisions.record(jobId, "CONFIRMED", "공고 보정 완료 · " + eligibilityBlocker, announcement.getVersion(),
                    "REVIEW");
            return;
        }
        Set<String> unconfirmed = unconfirmedRequirements(tree);
        ExtractionDraft eligibilityDraft = publishEligibility(id, job, unconfirmed, previouslyPublished);
        List<String> reasons = new ArrayList<>(List.of("공고와 신청자격 공개 완료"));
        if (!unconfirmed.isEmpty()) {
            reasons.add("원문으로 뜻을 확인하지 못한 요건 " + unconfirmed.size() + "개는 판정하지 않고 공고문에서 확인할 자격으로 보임");
        }
        // 경로 연결 안내(대상 구분 없는 공급행에 모든 경로를 이음, 공통 요건만 담은 경로 등)는 판정을 넓히는 쪽이라 공개를 막지 않고
        // 판정 기록에만 남긴다.
        reasons.addAll(eligibilityDraft.notices());
        decisions.record(jobId, outcome(previouslyPublished, "CONFIRMED", "PUBLISHED"), String.join(" · ", reasons),
                announcement.getVersion(), "PUBLISHED");
    }

    /**
     * 신청자격을 공고와 함께 공개할 수 없는 사유. 없으면 null이다. 신청자격의 나이·기간은 공고의 공고일로 계산한다. 정정공고는 수집한
     * 공고일이 정정을 낸 날이라 공고문의 모집공고일과 다르면 기준일이 어긋나므로 사람이 기준일을 확인하게 남긴다. 운영자가 만든
     * 신청자격은 자동으로 바꾸지 않는다.
     */
    private String eligibilityBlocker(long id, JsonNode tree, boolean samePostedDate) {
        if (!samePostedDate) {
            return "정정공고의 공고일이 공고문의 모집공고일과 다릅니다. 신청자격 기준일을 확인하세요.";
        }
        if (!tree.path("publicationReview").path("eligibilityPublishable").booleanValue(false)) {
            return "신청자격을 추출하지 못했습니다. 신청자격을 확인하세요.";
        }
        if (rules.draft(id) != null || rules.published(id) != null) {
            return "기존 신청자격 검토본이 있습니다.";
        }
        return null;
    }

    /**
     * 공고와 같은 트랜잭션에서 신청자격을 만들어 공개한다. 만들거나 공개하지 못하면 보류해 공고 적용까지 함께 되돌린다. 이미 공개된
     * 공고면 신청자격 없이 다시 판정하도록 EligibilityUnavailable로 알린다. 신청자격 서비스의 거절 문구는 관리자 화면용이라 검수함에는
     * 보이지 않고 원인으로만 남는다.
     */
    private ExtractionDraft publishEligibility(long id, PdfExtractionJob job, Set<String> unconfirmed,
            boolean previouslyPublished) {
        ExtractionDraft draft;
        try {
            draft = eligibility.create(id, new DraftFromExtraction(job.getPdfSha256(), null, 0L), unconfirmed);
        } catch (EligibilityConflictException rejected) {
            throw unavailable("신청자격을 함께 공개하지 못했습니다. 신청자격 조건과 대상 연결을 확인하세요.", rejected,
                    previouslyPublished);
        }
        if (!draft.published()) {
            throw unavailable("공고가 공개 중인 최신 공고가 아니라 신청자격을 공개하지 못했습니다.", null, previouslyPublished);
        }
        return draft;
    }

    private static PublicationHold unavailable(String reason, Throwable cause, boolean previouslyPublished) {
        if (previouslyPublished) {
            return new EligibilityUnavailable(reason, cause);
        }
        return new PublicationHold(reason, cause);
    }

    /** 이미 공개된 공고에서 신청자격을 만들지 못했다. 공고 적용은 되돌려졌고 신청자격 없이 다시 판정한다. */
    private static final class EligibilityUnavailable extends PublicationHold {
        EligibilityUnavailable(String reason, Throwable cause) {
            super(reason, cause);
        }
    }

    /**
     * 자동 보정은 비어 있는 값만 채우고 이미 있는 값은 바꾸지 않는다. 수집한 유형 '기타'는 기관 분류에 맞는 유형이 없었다는 뜻이라
     * 빈 값처럼 워커가 원문으로 확인한 유형으로 바꾼다. 접수·발표 날짜({@link #PDF_DATES})는 이 규칙을 따르지 않는다.
     */
    private static boolean fillsEmpty(Change field) {
        if (field.before() == null) {
            return true;
        }
        if (!(field.before() instanceof JsonNode before)) {
            return false;
        }
        if (before.isNull() || before.isMissingNode()) {
            return true;
        }
        if (before.isArray()) {
            return before.isEmpty();
        }
        return before.isString() && before.asString().equals(UNCLASSIFIED_TYPES.get(field.field()));
    }

    private static String outcome(boolean previouslyPublished, String confirmed, String published) {
        if (previouslyPublished) {
            return confirmed;
        }
        return published;
    }

    /** 워커가 원문 대조로 뜻을 확인하지 못했다고 남긴 요건의 근거 경로. 판정 기록(publicationReview)에도 그대로 남는다. */
    private static Set<String> unconfirmedRequirements(JsonNode tree) {
        return PublicationCorrection.array(tree.path("publicationReview"), "unconfirmedRequirements").stream()
                .map(JsonNode::asString).collect(Collectors.toUnmodifiableSet());
    }
}

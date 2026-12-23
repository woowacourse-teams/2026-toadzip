package com.toadzip.backend.correction.publication.service;

import static com.toadzip.backend.correction.publication.service.PublicationCorrection.require;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.dto.AttachmentContent;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.attachment.service.AnnouncementAttachmentService;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.apply.domain.CorrectionFields;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Apply;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Preview;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Request;
import com.toadzip.backend.correction.apply.service.AnnouncementJsonCorrectionService;
import com.toadzip.backend.correction.apply.service.LotParcels;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.Publication;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.PublicationMode;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionJob;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionSource;
import com.toadzip.backend.correction.extraction.repository.PdfExtractionJobRepository;
import com.toadzip.backend.correction.extraction.service.AnnouncementPdfExtractionService;
import com.toadzip.backend.correction.extraction.service.PdfAutoExtractionScheduler;
import com.toadzip.backend.correction.publication.domain.AutoPublicationCheck;
import com.toadzip.backend.correction.publication.domain.AutoPublicationCheck.FieldChange;
import com.toadzip.backend.correction.publication.domain.PublicationHold;
import com.toadzip.backend.correction.publication.repository.PdfPublicationDecisions;
import com.toadzip.backend.correction.publication.service.PublicationCorrection.Located;
import com.toadzip.backend.correction.publication.service.PublicationCorrection.Proposal;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.DraftFromExtraction;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.ExtractionDraft;
import com.toadzip.backend.eligibility.exception.EligibilityConflictException;
import com.toadzip.backend.eligibility.service.EligibilityExtractionDraftService;
import com.toadzip.backend.eligibility.service.EligibilityRuleSetService;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import com.toadzip.backend.writeownership.service.WriteOwnershipService.Execution;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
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

    private final PdfPublicationDecisions decisions;
    private final PdfExtractionJobRepository jobs;
    private final AnnouncementRepository announcements;
    private final AnnouncementAttachmentRepository attachments;
    private final AnnouncementAttachmentService documents;
    private final AnnouncementJsonCorrectionService corrections;
    private final PublicationCorrection proposals;
    private final NewComplexRegistration newComplexes;
    private final EligibilityRuleSetService rules;
    private final EligibilityExtractionDraftService eligibility;
    private final ObjectMapper json;
    private final Validator validator;
    private final Clock clock;
    private final TransactionTemplate transactions;
    private final WriteOwnershipService ownership;
    private final EntityManager entities;

    PdfPublicationService(PdfPublicationDecisions decisions, PdfExtractionJobRepository jobs,
            AnnouncementRepository announcements, AnnouncementAttachmentRepository attachments,
            AnnouncementAttachmentService documents,
            AnnouncementJsonCorrectionService corrections, PublicationCorrection proposals,
            NewComplexRegistration newComplexes,
            EligibilityRuleSetService rules, EligibilityExtractionDraftService eligibility, ObjectMapper json,
            Validator validator, Clock clock, PlatformTransactionManager transactionManager,
            WriteOwnershipService ownership, EntityManager entities) {
        this.decisions = decisions;
        this.jobs = jobs;
        this.announcements = announcements;
        this.attachments = attachments;
        this.documents = documents;
        this.corrections = corrections;
        this.proposals = proposals;
        this.newComplexes = newComplexes;
        this.rules = rules;
        this.eligibility = eligibility;
        this.json = json;
        this.validator = validator;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
        // 관리자 보정은 쓰기 소유권 없이 저장하므로 판정 도중에 같은 단지를 바꿀 수 있다. REPEATABLE_READ면 단지를 잠근 뒤에도 판정을
        // 시작할 때의 공급행을 읽어 방금 연결된 주택형을 휴지통으로 옮긴다. 관리자 보정과 같은 READ COMMITTED로 연다.
        this.transactions.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.ownership = ownership;
        this.entities = entities;
    }

    /**
     * 공고문을 기관 서버에서 다시 받는 동안에는 DB 트랜잭션, 공고 행 잠금, 수집 실행 소유권을 잡지 않는다. 공고를 읽고 쓰는 판정과
     * 적용만 소유권 안의 한 트랜잭션이다. 수집·정제가 돌고 있으면 판정하지 않고 WriteOwnershipUnavailableException을 던진다.
     * 지번으로 적힌 단지 주소의 주소 검색도 외부 호출이라 판정 트랜잭션을 열기 전에 해 둔다. 준비 단지 주소가 그 사이 수집으로 바뀌지
     * 않게 소유권은 잡은 뒤에 한다. 등록할 새 단지가 있는지는 판정해 봐야 알 수 있어, 있으면 판정을 되돌리고 그 위치를 찾은 뒤 다시
     * 판정한다.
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
            LotParcels parcels = proposals.lookUpParcels(job.getAnnouncementId(), tree);
            try {
                judge(job, input, tree, mode, new Located(parcels, NewComplexPlaces.NOT_LOOKED_UP));
            } catch (NewComplexesFound found) {
                judge(job, input, tree, mode, new Located(parcels, newComplexes.lookUp(found.addresses())));
            }
        }
    }

    /** 주소 검색을 쓰지 못한 채 보류된 판정은 검색이 되살아나면 달라질 수 있어, 재시도 기간에는 결정을 남기지 않고 다음 주기로 미룬다. */
    private void judge(PdfExtractionJob job, PdfExtractionInput input, JsonNode tree, PublicationMode mode,
            Located located) {
        try {
            judge(job, input, tree, mode, null, located);
        } catch (EligibilityUnavailable unavailable) {
            // 이미 공개된 공고라 신청자격을 만들지 못한 것만으로 공급표 확정까지 막지 않는다. 되돌린 판정을 신청자격 없이 다시 한다.
            log.warn("event=pdf.publication.eligibility_skipped jobId={}", job.getId(), unavailable);
            judge(job, input, tree, mode, unavailable.getMessage(), located);
        } catch (NewComplexesFound found) {
            throw found;
        } catch (PublicationHold hold) {
            if (!located.unavailable() || !withinRetryWindow(job)) {
                throw hold;
            }
            log.warn("event=pdf.publication.address_lookup_deferred jobId={}", job.getId(), hold);
        }
    }

    /** 모의 판정은 판정하면서 등록한 새 단지까지 모두 되돌리고 결과만 따로 남긴다. */
    private void judge(PdfExtractionJob job, PdfExtractionInput input, JsonNode tree, PublicationMode mode,
            String eligibilitySkipped, Located located) {
        Optional<Simulated> simulated = transactions.execute(status -> {
            Optional<Simulated> result = decide(job, input, tree, mode, eligibilitySkipped, located);
            if (result.isPresent()) {
                status.setRollbackOnly();
            }
            return result;
        });
        simulated.ifPresent(result -> transactions.executeWithoutResult(status -> {
            if (decisions.claim(job.getId())) {
                decisions.record(job.getId(), result.outcome(), result.reason(), null, null);
            }
        }));
    }

    /** 적용하지 않고 판정만 한 결과. */
    private record Simulated(String outcome, String reason) { }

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
     * located는 트랜잭션을 열기 전에 찾아 둔 단지 위치다. 모의 판정이면 아무것도 남기지 않고 결과를 돌려준다.
     */
    private Optional<Simulated> decide(PdfExtractionJob job, PdfExtractionInput input, JsonNode tree,
            PublicationMode mode, String eligibilitySkipped, Located located) {
        long jobId = job.getId();
        if (!decisions.claim(jobId)) {
            return Optional.empty();
        }
        long id = job.getAnnouncementId();
        Publication snapshot = input.publication();
        Announcement announcement = announcements.findByIdForUpdate(id).orElseThrow();
        AutoPublicationCheck check = new AutoPublicationCheck(announcement, snapshot);
        check.verifyUnchanged(decisions.isLatest(jobId, id));
        // 공고문 날짜로 바꾼 접수·발표일은 기관 값과 다른 채로 남는다. 공고문으로 확인한 차이라 다음 정제가 원천 검토로 다시 알리지
        // 않게 지금 원천을 확인한 것으로 둔다. 보류되면 함께 되돌려진다. 작업실 스냅숏은 공고 버전을 담으므로, 작업실을 읽는
        // 도중에 이 변경이 반영되어 버전이 달라지지 않게 읽기 전에 반영해 둔다.
        if (mode == PublicationMode.APPLY && snapshot.mode() == mode) {
            announcement.acknowledgeSourceAsOfNotice();
            announcements.flush();
        }
        String pdfPostedDate = tree.path("data").path("announcement").path("postedDate").asString(null);
        check.verifyPostedDate(pdfPostedDate);
        List<AnnouncementAttachment> files = attachments.findAllByAnnouncementIdIn(List.of(id));
        check.verifyNotice(files, PdfAutoExtractionScheduler.preferredPdf(files),
                PdfAutoExtractionScheduler.hasSeveralNotices(files), job.getFileName());
        Proposal proposal = proposals.prepare(corrections.workspace(id), tree,
                job.getCompletedAt().atOffset(ZoneOffset.UTC), jobId, located);
        Request request = proposal.request();
        require(validator.validate(request.correction()).isEmpty(), "공급표의 값·참조 형식을 확인하세요.");
        check.verifyApplicationOpen(request.document().announcement().applicationEndDate(),
                LocalDate.now(clock.withZone(ZoneId.of("Asia/Seoul"))));
        Preview preview = corrections.preview(id, request);
        boolean previouslyPublished = announcement.isPublished();
        check.verifyPublishable(preview.publishes());
        check.verifyFieldChanges(preview.fields().stream().map(PdfPublicationService::fieldChange).toList());
        // 원문으로 뜻을 확인하지 못한 요건은 목록으로 내릴 뿐 막지 않는다. 관리자 PDF 보정도 같은 규칙을 따른다
        // (AnnouncementCorrectionApplyService).
        String eligibilityBlocker = eligibilitySkipped;
        if (eligibilityBlocker == null) {
            eligibilityBlocker = check.eligibilityBlocker(pdfPostedDate,
                    tree.path("publicationReview").path("eligibilityPublishable").booleanValue(false),
                    () -> rules.draft(id) != null || rules.published(id) != null);
        }
        check.verifyEligibility(eligibilityBlocker);
        if (mode != PublicationMode.APPLY || snapshot.mode() != mode) {
            return Optional.of(new Simulated(outcome(previouslyPublished, "WOULD_CONFIRM", "WOULD_PUBLISH"),
                    withRegistered("공개 기준 통과 · 모의 판정", proposal)));
        }
        applyLatest(id, new Apply(request, preview.confirmationToken()));
        // 신청자격 작성은 공급대상과 공고 공개 상태를 DB에서 다시 읽으므로 적용한 공고를 먼저 반영한다.
        announcements.flush();
        long appliedVersion = announcements.findById(id).orElseThrow().getVersion();
        if (eligibilityBlocker != null) {
            decisions.record(jobId, "CONFIRMED",
                    withRegistered("공고 보정 완료 · " + eligibilityBlocker, proposal), appliedVersion, "REVIEW");
            return Optional.empty();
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
        decisions.record(jobId, outcome(previouslyPublished, "CONFIRMED", "PUBLISHED"),
                withRegistered(String.join(" · ", reasons), proposal), appliedVersion, "PUBLISHED");
        return Optional.empty();
    }

    /** 공고문으로 새로 등록한 단지가 있으면 그 이름을 판정 기록에 남긴다. 등록이 맞는지 운영자가 되짚어 볼 근거다. */
    private static String withRegistered(String reason, Proposal proposal) {
        if (proposal.registeredComplexes().isEmpty()) {
            return reason;
        }
        return reason + " · 새 단지 등록: " + String.join(", ", proposal.registeredComplexes());
    }

    /**
     * 보정 적용이 단지를 잠근 뒤 단지·주택형을 DB에서 다시 읽도록 미리보기가 읽어 둔 엔티티를 비운다. 비우지 않으면 잠금을 기다리는
     * 동안 바뀐 주택형을 이전 값으로 비교하고 덮는다. 미리보기와 달라졌으면 다시 하면 풀리는 충돌이라 다음 주기에 다시 판정한다.
     * 이 뒤로 판정 앞부분에서 읽은 공고는 더 관리되지 않으므로 다시 조회해 쓴다.
     */
    private void applyLatest(long id, Apply apply) {
        entities.flush();
        entities.clear();
        try {
            corrections.apply(id, apply, PdfPublicationScheduler.ACTOR);
        } catch (AdminDataConflictException changed) {
            throw new OptimisticLockingFailureException("판정 중에 공고나 단지가 바뀌었습니다.", changed);
        }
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

    /** 미리보기의 기본정보 변경을 기존 값이 비었는지와 기존 글자 값으로 읽는다. 기존 값은 지금 기본정보를 옮긴 Map·List·글자다. */
    private static FieldChange fieldChange(CorrectionFields.FieldChange change) {
        boolean empty = change.before() == null || change.before() instanceof List<?> list && list.isEmpty();
        String text = change.before() instanceof String value ? value : null;
        return new FieldChange(change.field(), empty, text);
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

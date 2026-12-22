package com.toadzip.backend.correction.apply.service;

import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Applied;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Apply;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.EligibilityResult;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Workspace;
import com.toadzip.backend.correction.apply.exception.AnnouncementEligibilityUnavailableException;
import com.toadzip.backend.eligibility.dto.EligibilityRequests.DraftFromExtraction;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.ExtractionDraft;
import com.toadzip.backend.eligibility.dto.EligibilityResponses.RuleSet;
import com.toadzip.backend.eligibility.exception.EligibilityConflictException;
import com.toadzip.backend.eligibility.service.EligibilityExtractionDraftService;
import com.toadzip.backend.eligibility.service.EligibilityRuleSetService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 관리자 PDF 보정의 적용과 신청자격 반영. 신청자격은 적용한 공급대상에 경로를 이어 만들므로 보정 적용 뒤에 만든다.
 * 미확정 공고를 공개하는 보정은 신청자격을 같은 트랜잭션에서 만들어 공고와 함께 공개하고, 만들지 못하면 보정 적용까지 되돌린다.
 * 관리자가 신청자격 없이 공개를 고른 경우에만 공고만 공개한다(사용자 결정: 확인 후 신청자격 없이 공개).
 * 이미 공개된 공고의 보정은 공급표를 먼저 적용하고 신청자격은 이어서 반영해, 신청자격을 만들지 못해도 공급표 적용은 남긴다
 * (자동 공개의 확정과 같은 규칙: {@code PdfPublicationService}). 공개 요청(publish)이 와도 공고가 이미 공개됐으면(화면을 연 사이 자동
 * 공개된 경우) 이 규칙을 따른다. 신청자격을 반영할 PDF 해시가 없는 요청은 신청자격을 건드리지 않는다.
 */
@Slf4j
@Service
public class AnnouncementCorrectionApplyService {
    private final AnnouncementJsonCorrectionService corrections;
    private final EligibilityExtractionDraftService eligibility;
    private final EligibilityRuleSetService rules;
    private final AnnouncementRepository announcements;
    private final TransactionTemplate transactions;

    public AnnouncementCorrectionApplyService(AnnouncementJsonCorrectionService corrections,
            EligibilityExtractionDraftService eligibility, EligibilityRuleSetService rules,
            AnnouncementRepository announcements, PlatformTransactionManager transactionManager) {
        this.corrections = corrections;
        this.eligibility = eligibility;
        this.rules = rules;
        this.announcements = announcements;
        // 격리 수준은 보정 적용(corrections.apply)이 혼자 돌 때와 같은 기본값으로 둔다.
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public Applied apply(long id, Apply apply, String actor) {
        String pdfSha256 = apply.eligibilityPdfSha256();
        if (pdfSha256 == null || apply.publishWithoutEligibility()) {
            return Applied.of(corrections.apply(id, apply, actor), null);
        }
        // 공개 여부는 보정 적용이 공고 잠금 아래 다시 정한다. 이 읽기와 적용 사이에 공고가 공개되면 함께 공개 경로에서 409가 나고,
        // 관리자가 신청자격 없이 공개를 고르면 공급표만 적용된다.
        if (apply.request().publish() && !published(id)) {
            return transactions.execute(status -> publishTogether(id, apply, actor, pdfSha256));
        }
        Workspace workspace = corrections.apply(id, apply, actor);
        try {
            return Applied.of(workspace, EligibilityResult.of(create(id, pdfSha256)));
        } catch (EligibilityConflictException rejected) {
            return Applied.of(workspace, EligibilityResult.failed(rejected.getMessage()));
        } catch (PessimisticLockingFailureException busy) {
            // 보정은 이미 저장됐다. 그대로 올리면 저장까지 거절된 409로 보인다.
            log.warn("event=announcement.correction.eligibility_lock_failed announcementId={}", id, busy);
            return Applied.of(workspace, EligibilityResult.failed("다른 저장과 겹쳐 신청자격을 반영하지 못했습니다. 다시 반영해 주세요."));
        }
    }

    private Applied publishTogether(long id, Apply apply, String actor, String pdfSha256) {
        Workspace workspace = corrections.apply(id, apply, actor);
        ExtractionDraft draft;
        try {
            draft = create(id, pdfSha256);
        } catch (EligibilityConflictException rejected) {
            throw new AnnouncementEligibilityUnavailableException(rejected.getMessage(), rejected);
        }
        if (!draft.published()) {
            throw new AnnouncementEligibilityUnavailableException(
                    "공고가 공개되지 않아 신청자격을 함께 공개하지 못했습니다. 공개 전 확인 값을 확인해 주세요.", null);
        }
        return Applied.of(workspace, EligibilityResult.of(draft));
    }

    /** 엔티티를 올리지 않고 묻는다. 올리면 보정 적용의 잠금 조회가 이 읽기 때의 공고 상태를 그대로 쓸 수 있다. */
    private boolean published(long id) {
        return announcements.existsPublishedById(id);
    }

    /** 최신 PDF 추출로 신청자격을 만들어 반영한다. 적용한 공급행이 바뀌었을 수 있어 이미 있는 초안도 바꾼다. */
    private ExtractionDraft create(long id, String pdfSha256) {
        RuleSet draft = rules.draft(id);
        DraftFromExtraction request = draft == null
                ? new DraftFromExtraction(pdfSha256, null, 0L)
                : new DraftFromExtraction(pdfSha256, draft.id(), draft.revision());
        return eligibility.create(id, request);
    }
}

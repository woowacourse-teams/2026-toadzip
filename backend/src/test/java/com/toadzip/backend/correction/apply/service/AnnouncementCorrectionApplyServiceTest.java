package com.toadzip.backend.correction.apply.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Apply;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Request;
import com.toadzip.backend.correction.apply.dto.AnnouncementJsonCorrection.Workspace;
import com.toadzip.backend.eligibility.service.EligibilityExtractionDraftService;
import com.toadzip.backend.eligibility.service.EligibilityRuleSetService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.transaction.PlatformTransactionManager;

class AnnouncementCorrectionApplyServiceTest {

    @Test
    void 보정을_저장한_뒤_신청자격이_잠금에_실패하면_저장은_됐다고_알리고_신청자격만_실패로_남긴다() {
        var corrections = mock(AnnouncementJsonCorrectionService.class);
        var rules = mock(EligibilityRuleSetService.class);
        var service = new AnnouncementCorrectionApplyService(corrections, mock(EligibilityExtractionDraftService.class),
                rules, mock(AnnouncementRepository.class), mock(PlatformTransactionManager.class));
        var apply = new Apply(mock(Request.class), "token", "a".repeat(64), false);
        when(corrections.apply(1, apply, "admin")).thenReturn(mock(Workspace.class));
        when(rules.draft(1)).thenThrow(new CannotAcquireLockException("교착"));

        var applied = service.apply(1, apply, "admin");

        assertThat(applied.eligibility().published()).isFalse();
        assertThat(applied.eligibility().error()).contains("다시 반영해 주세요");
    }
}

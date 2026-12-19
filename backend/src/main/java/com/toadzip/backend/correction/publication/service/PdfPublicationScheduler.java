package com.toadzip.backend.correction.publication.service;

import com.toadzip.backend.correction.automation.configuration.AnnouncementAutomationProperties;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput.PublicationMode;
import com.toadzip.backend.correction.publication.domain.PublicationHold;
import com.toadzip.backend.correction.publication.repository.PdfPublicationDecisions;
import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.global.config.SchedulingConfig;
import com.toadzip.backend.writeownership.exception.WriteOwnershipUnavailableException;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class PdfPublicationScheduler {
    public static final String ACTOR = "pdf-publication-agent";
    private final PdfPublicationDecisions decisions;
    private final PdfPublicationService service;
    private final PublicationMode mode;

    PdfPublicationScheduler(PdfPublicationDecisions decisions, PdfPublicationService service,
            AnnouncementAutomationProperties properties) {
        this.decisions = decisions;
        this.service = service;
        this.mode = properties.pdfPublication().mode();
    }

    @Scheduled(fixedDelayString = "${announcement.pdf-auto-extraction.check-interval}",
            initialDelayString = "${announcement.pdf-auto-extraction.initial-delay}",
            scheduler = SchedulingConfig.AUTO_RUN_SCHEDULER)
    public void process() {
        if (mode == PublicationMode.OFF) {
            return;
        }
        var previous = SecurityContextHolder.getContext();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR, null,
                List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        try {
            SecurityContextHolder.setContext(context);
            for (Long job : decisions.pending()) {
                try {
                    service.process(job, mode);
                } catch (WriteOwnershipUnavailableException busy) {
                    // 수집·정제가 공고를 고치는 중이다. 결정을 남기지 않고 이번 주기를 끝내 다음 주기에 다시 판정한다.
                    return;
                } catch (RuntimeException failure) {
                    recordFailure(job, failure);
                }
            }
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    /** 다시 하면 풀리는 실패는 결정을 남기지 않아 다음 주기에 다시 판정한다. 그 밖의 실패는 검수로 넘긴다. */
    private void recordFailure(long job, RuntimeException failure) {
        if (service.retriesNextCycle(job, failure)) {
            log.warn("event=pdf.publication.deferred jobId={}", job, failure);
            return;
        }
        log.warn("event=pdf.publication.held jobId={}", job, failure);
        decisions.record(job, "REVIEW", reasonOf(failure), null, null);
    }

    /**
     * 보류 사유와 보정 서비스의 충돌 안내 문구만 검수함에 그대로 보인다. IllegalArgumentException은 JDK·내부 검증 문구가 섞여
     * 있어 보이지 않는다. 그 밖의 실패 원인은 로그에만 남긴다.
     */
    private static String reasonOf(RuntimeException failure) {
        boolean readable = failure instanceof PublicationHold || failure instanceof AdminDataConflictException;
        if (readable && failure.getMessage() != null) {
            return failure.getMessage();
        }
        return "자동 보정 실패 · 원문과 변경안을 확인하세요.";
    }
}

package com.toadzip.backend.announcement.service;

import com.toadzip.backend.announcement.domain.AutoRunSetting;
import com.toadzip.backend.announcement.domain.PdfExtractionInput.PublicationMode;
import com.toadzip.backend.announcement.domain.PdfExtractionJob;
import com.toadzip.backend.announcement.dto.response.AutoRunStatus;
import com.toadzip.backend.announcement.repository.AnnouncementSearchRepository;
import com.toadzip.backend.announcement.repository.AutoRunSettingRepository;
import com.toadzip.backend.announcement.repository.PdfExtractionJobRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 공고 자동 수집과 공고문 PDF 자동 추출을 서버를 다시 띄우지 않고 함께 켜고 끈다. 관리자가 바꾼 값은 DB에 남아 모든 서버의
 * 두 스케줄러가 다음 주기에 읽는다. 바꾼 적이 없으면 announcement.auto-run.enabled(환경 변수 ANNOUNCEMENT_AUTO_RUN_ENABLED)를 따른다.
 */
@Slf4j
@Service
@Transactional(readOnly = true)
public class AutoRunSettingService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final AutoRunSettingRepository settings;
    private final AnnouncementSearchRepository announcements;
    private final PdfExtractionJobRepository jobs;
    private final Clock clock;
    private final boolean defaultEnabled;
    private final PublicationMode publicationMode;
    private final int maxInFlight;

    public AutoRunSettingService(
            AutoRunSettingRepository settings,
            AnnouncementSearchRepository announcements,
            PdfExtractionJobRepository jobs,
            Clock clock,
            @Value("${announcement.auto-run.enabled}") boolean defaultEnabled,
            @Value("${announcement.pdf-publication.mode}") PublicationMode publicationMode,
            @Value("${announcement.pdf-auto-extraction.max-in-flight}") int maxInFlight
    ) {
        this.settings = settings;
        this.announcements = announcements;
        this.jobs = jobs;
        this.clock = clock;
        this.defaultEnabled = defaultEnabled;
        this.publicationMode = publicationMode;
        this.maxInFlight = maxInFlight;
    }

    public boolean enabled() {
        return stored().map(AutoRunSetting::isEnabled).orElse(defaultEnabled);
    }

    public AutoRunStatus status() {
        Instant now = clock.instant();
        Optional<AutoRunSetting> stored = stored();
        long notExtracted = announcements.countOpenStages(LocalDate.ofInstant(now, SEOUL))
                .getOrDefault("NOT_EXTRACTED", 0L);
        long inFlight = jobs.countByKindAndRequestSourceAndStatusIn(PdfExtractionJob.KIND, PdfExtractionJob.BATCH,
                PdfAutoExtractionScheduler.ACTIVE);
        return new AutoRunStatus(stored.map(AutoRunSetting::isEnabled).orElse(defaultEnabled),
                stored.map(AutoRunSetting::getUpdatedBy).orElse(null),
                stored.map(AutoRunSetting::getUpdatedAt).orElse(null),
                publicationMode, notExtracted, inFlight, maxInFlight, now);
    }

    /** 끄면 다음 주기부터 새 수집을 시작하지 않고 새 추출 작업을 넣지 않는다. 이미 시작한 수집과 넣은 작업은 그대로 처리된다. */
    @Transactional
    public AutoRunStatus change(boolean enabled, String admin) {
        settings.save(enabled, admin, clock.instant());
        log.info("event=announcement.auto_run.toggled enabled={} admin={}", enabled, admin);
        return status();
    }

    private Optional<AutoRunSetting> stored() {
        return settings.findById(AutoRunSetting.ID);
    }
}

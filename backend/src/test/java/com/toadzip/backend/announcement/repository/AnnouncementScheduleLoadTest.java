package com.toadzip.backend.announcement.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.global.config.ClockConfig;
import com.toadzip.backend.global.config.JpaAuditingConfig;
import com.toadzip.backend.housing.domain.AgencyCode;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 접수 일정 세 날짜가 모두 빈 공고는 JPA가 일정 값 객체를 null로 읽고, 공고가 그 자리를 빈 일정으로 바꿔 둔다. 이 바꿔 두기를 변경으로 보면
 * 읽기만 한 트랜잭션도 버전을 올려, 버전을 비교하는 자동 공개가 계속 보류된다. 트랜잭션을 실제로 커밋해 버전이 그대로인지 본다.
 */
@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import({ClockConfig.class, JpaAuditingConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AnnouncementScheduleLoadTest {

    private static final String IDENTIFIER = "SH:schedule-load-test";

    @Autowired private AnnouncementRepository announcements;
    @Autowired private PlatformTransactionManager transactionManager;

    @AfterEach
    void cleanUp() {
        transactions().executeWithoutResult(status -> announcements.findBySourceAnnouncementIdentifier(IDENTIFIER)
                .ifPresent(announcements::delete));
    }

    @Test
    void 날짜가_모두_빈_공고를_읽기만_하면_버전이_오르지_않는다() {
        long id = transactions().execute(status -> announcements.save(Announcement.createUnconfirmed(IDENTIFIER,
                "일정 없는 공고", AgencyCode.SH, LocalDate.of(2026, 12, 1), "https://example.com/notice")).getId());
        long versionBefore = version(id);

        transactions().executeWithoutResult(status -> {
            Announcement announcement = announcements.findById(id).orElseThrow();
            assertThat(announcement.getApplicationStartDate()).isNull();
            assertThat(announcement.hasPublishRequirements()).isFalse();
        });

        assertThat(version(id)).isEqualTo(versionBefore);
    }

    private long version(long id) {
        return transactions().execute(status -> announcements.findById(id).orElseThrow().getVersion());
    }

    private TransactionTemplate transactions() {
        return new TransactionTemplate(transactionManager);
    }
}

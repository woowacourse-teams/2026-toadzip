package com.toadzip.backend;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.datachange.domain.AdminDataChange;
import com.toadzip.backend.housing.domain.Address;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.global.config.JpaAuditingConfig;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("test")
@Import(JpaAuditingConfig.class)
class JpaAuditingPersistenceTest {

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void 저장할_때_주입한_Clock의_시각을_생성_시각으로_남긴다() {
        Announcement announcement = AnnouncementFixture.announcement().build();
        AdminDataChange change = new AdminDataChange("ANNOUNCEMENT", 1L, "UPDATE", "admin", "{}", "{}");
        entityManager.persist(announcement);
        entityManager.persist(change);
        HousingComplex housingComplex = HousingComplex.create("감사 단지", "auditing-complex", RentalType.HAPPY_HOUSING,
                Address.create("서울 중구 세종대로 110", "1114010100100010000", "1114010100", "11", "11140",
                        new BigDecimal("37.5"), new BigDecimal("126.9")),
                100, AgencyCode.LH, LocalDate.of(2020, 1, 1), "개별난방", "아파트", "계단식", true, 80, null, null);
        entityManager.persist(housingComplex);
        entityManager.flush();
        entityManager.clear();

        assertThat(entityManager.find(Announcement.class, announcement.getId()).getCreatedAt())
                .isEqualTo(FIXED_NOW);
        assertThat(entityManager.find(AdminDataChange.class, change.getId()).getOccurredAt())
                .isEqualTo(FIXED_NOW);
        assertThat(entityManager.find(HousingComplex.class, housingComplex.getId()).getCreatedAt())
                .isEqualTo(FIXED_NOW);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        }
    }
}

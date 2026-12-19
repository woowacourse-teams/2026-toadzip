package com.toadzip.backend.correction.extraction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.announcement.repository.AnnouncementRepository;
import com.toadzip.backend.correction.extraction.domain.PdfExtractionInput;
import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.housing.domain.RentalType;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

/** PDF 추출 입력. 공고의 임대유형을 담고 기관 공급 원천 행은 담지 않는다. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PdfExtractionInputsIntegrationTest {

    @Autowired private PdfExtractionInputs inputs;
    @Autowired private AnnouncementRepository announcements;

    @Test
    void 관리자_작업과_자동_작업_모두_공고의_임대유형을_담는다() {
        // 워커가 형명 끝 신청자 표기를 공급대상으로 나눌 때 표기 없는 행을 '일반'으로 부를지 이 값으로 정한다.
        Announcement announcement = announcement("LH:9103", AgencyCode.LH);
        ReflectionTestUtils.setField(announcement, "supplyType", RentalType.NATIONAL_RENTAL);
        announcements.saveAndFlush(announcement);

        assertThat(inputs.read(announcement.getId()).rentalType()).isEqualTo(RentalType.NATIONAL_RENTAL);
        assertThat(inputs.readBatch(announcement.getId(), 1L).rentalType()).isEqualTo(RentalType.NATIONAL_RENTAL);
    }

    @Test
    void 없는_공고의_관리자_작업_입력은_비어_있다() {
        assertThat(inputs.read(-1L)).isEqualTo(new PdfExtractionInput(null, null));
    }

    private Announcement announcement(String identifier, AgencyCode provider) {
        return announcements.saveAndFlush(AnnouncementFixture.unconfirmed(identifier, "입주자 모집공고", provider,
                LocalDate.of(2026, 7, 10), "https://example.com/" + identifier));
    }
}

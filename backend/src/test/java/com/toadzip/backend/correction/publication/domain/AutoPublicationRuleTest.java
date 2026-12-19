package com.toadzip.backend.correction.publication.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.announcement.domain.AgencyAnnouncementSnapshot;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementPublicationType;
import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AutoPublicationRuleTest {

    /** 자동 공개는 사람이 손대지 않고 확인할 원천 변경이 없는 원공고·정정공고만 공고문으로 값을 정한다. */
    @ParameterizedTest(name = "{0}: 자동 공개 가능={1}")
    @CsvSource({
            "UNTOUCHED,        true",
            "ADMIN_REVISED,    false",
            "SUPPLY_CONFIRMED, false",
            "TRASHED,          false",
            "SOURCE_REVIEW,    false",
            "CORRECTION,       true",
            "CANCELLATION,     false"
    })
    void 자동_공개는_사람이_손대지_않고_원천_확인이_없는_취소공고_아닌_공고만_한다(String state, boolean allowed) {
        AnnouncementFixture fixture = AnnouncementFixture.announcement().unconfirmed();
        Announcement announcement = switch (state) {
            case "ADMIN_REVISED" -> fixture.adminRevised().build();
            case "SUPPLY_CONFIRMED" -> fixture.supplyConfirmed().build();
            case "TRASHED" -> fixture.trashed().build();
            case "CORRECTION", "CANCELLATION" -> revisionOf(AnnouncementPublicationType.valueOf(state));
            default -> fixture.build();
        };
        if (state.equals("SOURCE_REVIEW")) {
            announcement.observeSource(new AgencyAnnouncementSnapshot(null, null, null, null, null, null, null,
                    List.of()), true);
        }

        assertThat(AutoPublicationRule.allows(announcement)).isEqualTo(allowed);
    }

    private static Announcement revisionOf(AnnouncementPublicationType type) {
        Announcement original = AnnouncementFixture.announcement().build();
        return AnnouncementFixture.announcement()
                .revisionOf(original, original.getSourceAnnouncementIdentifier(), type).build();
    }
}

package com.toadzip.backend.announcement.query.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class AnnouncementProcessingStageTest {

    @Test
    void 단계_필터_허용_형식은_빈_값과_모든_단계_값만_받는다() {
        List<String> expected = new ArrayList<>(AnnouncementProcessingStage.VALUES);
        expected.add(0, "");

        assertThat(List.of(AnnouncementProcessingStage.FILTER_PATTERN.split("\\|", -1)))
                .containsExactlyElementsOf(expected);
    }
}

package com.toadzip.backend.announcement.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.housing.domain.AgencyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class SourceKeyTest {

    @ParameterizedTest
    @CsvSource({
            "LH:2026000123, LH, 2026000123",
            "GH:801, GH, 801",
            "SH:309337, SH, 309337",
            "ADMIN_ENTRY-ANNOUNCEMENT-5f0c, , ANNOUNCEMENT-5f0c"
    })
    void 저장된_원천_공고_식별자를_기관과_ID로_읽고_같은_문자열로_되돌린다(String stored, AgencyCode agency, String id) {
        SourceKey key = SourceKey.parse(stored);

        assertThat(key).isEqualTo(new SourceKey(agency, id));
        assertThat(key.value()).isEqualTo(stored);
    }

    @Test
    void 원천을_수집하는_기관은_모두_기관_코드_접두사로_키를_만들고_읽는다() {
        assertThat(AgencyCode.collected()).isNotEmpty().allSatisfy(agency -> {
            SourceKey key = SourceKey.of(agency, "1");

            assertThat(key.value()).isEqualTo(agency.name() + ":1");
            assertThat(SourceKey.parse(key.value())).isEqualTo(key);
            assertThat(key.origin()).isEqualTo(agency.name() + "_SOURCE");
        });
    }

    @Test
    void 원천을_수집하지_않는_기관으로는_키를_만들_수_없다() {
        assertThatThrownBy(() -> SourceKey.of(AgencyCode.ETC, "1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceKey.parse("ETC:1")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "LH, LH:2026000123",
            "GH, GH:801",
            "SH, SH:309337",
            "ADMIN, ADMIN_ENTRY-ANNOUNCEMENT-5f0c"
    })
    void 원천별로_만든_키는_기존_저장_형식과_같다(String source, String stored) {
        SourceKey key = switch (source) {
            case "LH" -> SourceKey.of(AgencyCode.LH, "2026000123");
            case "GH" -> SourceKey.of(AgencyCode.GH, "801");
            case "SH" -> SourceKey.of(AgencyCode.SH, "309337");
            default -> SourceKey.adminAnnouncement("5f0c");
        };

        assertThat(key.value()).isEqualTo(stored);
        assertThat(SourceKey.parse(stored)).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"21026", "GHX801", "gh:801", "LH:", "ADMIN_ENTRY-", ""})
    void 알려진_원천_접두사와_ID가_없는_식별자는_거부한다(String stored) {
        assertThatThrownBy(() -> SourceKey.parse(stored)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 빈_원천_ID로는_키를_만들_수_없다() {
        assertThatThrownBy(() -> SourceKey.of(AgencyCode.LH, "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceKey.of(AgencyCode.GH, " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SourceKey.of(AgencyCode.SH, null)).isInstanceOf(IllegalArgumentException.class);
    }
}

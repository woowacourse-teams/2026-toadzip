package com.toadzip.backend.announcement.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SourceKeyTest {

    @ParameterizedTest
    @CsvSource({
            "LH:2026000123, LH, 2026000123",
            "GH:801, GH, 801",
            "SH:309337, SH, 309337",
            "ADMIN_ENTRY-ANNOUNCEMENT-5f0c, ADMIN_ENTRY, ANNOUNCEMENT-5f0c",
            "21026, MYHOME, 21026",
            "GHX801, MYHOME, GHX801",
            "gh:801, MYHOME, gh:801"
    })
    void 저장된_원천_공고_식별자를_종류와_ID로_읽고_같은_문자열로_되돌린다(String stored, SourceKey.Kind kind, String id) {
        SourceKey key = SourceKey.parse(stored);

        assertThat(key).isEqualTo(new SourceKey(kind, id));
        assertThat(key.value()).isEqualTo(stored);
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
            case "LH" -> SourceKey.lh("2026000123");
            case "GH" -> SourceKey.gh("801");
            case "SH" -> SourceKey.sh("309337");
            default -> SourceKey.adminAnnouncement("5f0c");
        };

        assertThat(key.value()).isEqualTo(stored);
    }
}

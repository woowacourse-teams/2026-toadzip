package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.correction.apply.domain.CorrectionFields.ValueShape;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CorrectionFieldsTest {

    private static CorrectionFields fields(String... unresolved) {
        return new CorrectionFields(new UnresolvedPaths(List.of(unresolved)));
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "name,                   announcement.name",
            "applicationEndDate,     announcement.applicationEndDate",
            "originalUrl,            source.originalUrl",
            "receptionPlaces,        receptionPlaces"
    })
    void 항목마다_공고_JSON의_정해진_경로에서_읽는다(String field, String path) {
        assertThat(fields().inputPath(field)).isEqualTo(path);
    }

    @Test
    void 지원하지_않거나_이미_고른_항목은_거절한다() {
        CorrectionFields fields = fields();
        fields.inputPath("name");

        assertThatThrownBy(() -> fields.inputPath("name")).isInstanceOf(AdminDataInvalidException.class)
                .hasMessage("지원하지 않거나 중복된 기본정보 항목입니다: name");
        assertThatThrownBy(() -> fields.inputPath("viewCount")).isInstanceOf(AdminDataInvalidException.class)
                .hasMessage("지원하지 않거나 중복된 기본정보 항목입니다: viewCount");
    }

    @Test
    void 접수처는_목록_나머지는_단일_값이면_적용할_수_있다() {
        CorrectionFields fields = fields();

        assertThatCode(() -> fields.verifyReadable("name", ValueShape.SINGLE)).doesNotThrowAnyException();
        assertThatCode(() -> fields.verifyReadable("receptionPlaces", ValueShape.LIST)).doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "{0}의 값이 {1}이면 거절")
    @CsvSource({
            "name,             MISSING, announcement.name",
            "name,             LIST,    announcement.name",
            "name,             OBJECT,  announcement.name",
            "receptionPlaces,  SINGLE,  receptionPlaces",
            "receptionPlaces,  MISSING, receptionPlaces"
    })
    void 값이_없거나_모양이_다르면_거절한다(String field, ValueShape shape, String path) {
        assertThatThrownBy(() -> fields().verifyReadable(field, shape)).isInstanceOf(AdminDataInvalidException.class)
                .hasMessage("미확인 항목은 적용할 수 없습니다: " + path);
    }

    @Test
    void 미확인_경로의_항목은_값이_있어도_거절한다() {
        assertThatThrownBy(() -> fields("$.source").verifyReadable("originalUrl", ValueShape.SINGLE))
                .isInstanceOf(AdminDataInvalidException.class)
                .hasMessage("미확인 항목은 적용할 수 없습니다: source.originalUrl");
    }

    @Test
    void 고른_항목을_지금_기본정보에_합치고_값이_다른_항목만_바뀐_항목으로_남긴다() {
        Map<String, Object> current = new LinkedHashMap<>();
        current.put("name", "옛 공고명");
        current.put("postedDate", "2026-08-01");
        current.put("winnerAnnouncementDate", null);
        current.put("receptionPlaces", List.of());
        Map<String, Object> document = Map.of(
                "announcement", Map.of("name", "새 공고명", "postedDate", "2026-08-01", "winnerAnnouncementDate", "2026-09-01"),
                "source", Map.of("originalUrl", "https://example.com/notice"),
                "receptionPlaces", List.of(Map.of("name", "주택홍보관")));

        var merged = fields().merge(List.of("postedDate", "name", "winnerAnnouncementDate", "originalUrl", "receptionPlaces"),
                current, document);

        assertThat(merged.changes()).containsExactly(
                new CorrectionFields.FieldChange("name", "옛 공고명", "새 공고명"),
                new CorrectionFields.FieldChange("winnerAnnouncementDate", null, "2026-09-01"),
                new CorrectionFields.FieldChange("originalUrl", null, "https://example.com/notice"),
                new CorrectionFields.FieldChange("receptionPlaces", List.of(), List.of(Map.of("name", "주택홍보관"))));
        assertThat(merged.after()).containsEntry("name", "새 공고명").containsEntry("postedDate", "2026-08-01")
                .containsEntry("originalUrl", "https://example.com/notice");
        assertThat(current).containsEntry("name", "옛 공고명");
    }

    @Test
    void 합칠_값이_없거나_모양이_다르면_합치기_전에_거절한다() {
        Map<String, Object> document = Map.of("announcement", Map.of("name", Map.of("text", "객체")),
                "receptionPlaces", "목록 아님");

        assertThatThrownBy(() -> fields().merge(List.of("postedDate"), Map.of(), document))
                .isInstanceOf(AdminDataInvalidException.class).hasMessage("미확인 항목은 적용할 수 없습니다: announcement.postedDate");
        assertThatThrownBy(() -> fields().merge(List.of("name"), Map.of(), document))
                .isInstanceOf(AdminDataInvalidException.class).hasMessage("미확인 항목은 적용할 수 없습니다: announcement.name");
        assertThatThrownBy(() -> fields().merge(List.of("receptionPlaces"), Map.of(), document))
                .isInstanceOf(AdminDataInvalidException.class).hasMessage("미확인 항목은 적용할 수 없습니다: receptionPlaces");
    }
}

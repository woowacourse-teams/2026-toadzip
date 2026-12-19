package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.correction.apply.domain.CorrectionFields.ValueShape;
import java.util.List;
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

        assertThatThrownBy(() -> fields.inputPath("name")).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("지원하지 않거나 중복된 기본정보 항목입니다: name");
        assertThatThrownBy(() -> fields.inputPath("viewCount")).isInstanceOf(IllegalArgumentException.class)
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
        assertThatThrownBy(() -> fields().verifyReadable(field, shape)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("미확인 항목은 적용할 수 없습니다: " + path);
    }

    @Test
    void 미확인_경로의_항목은_값이_있어도_거절한다() {
        assertThatThrownBy(() -> fields("$.source").verifyReadable("originalUrl", ValueShape.SINGLE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("미확인 항목은 적용할 수 없습니다: source.originalUrl");
    }
}

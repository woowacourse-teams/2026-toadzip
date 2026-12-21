package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class UnresolvedPathsTest {

    @ParameterizedTest(name = "미확인 {0}, 입력 {1}: 겹침={2}")
    @CsvSource({
            "announcement.name,      announcement.name,    true",
            "$.announcement.name,    announcement.name,    true",
            "$announcement.name,     announcement.name,    true",
            "announcement,           announcement.name,    true",
            "schedules,              schedules[0],         true",
            "announcement.name,      announcement,         true",
            "schedules[1].name,      schedules[1],         true",
            "announcement.name,      announcement.nameKo,  false",
            "schedules[1],           schedules[10],        false",
            "attachments[0],         schedules[0],         false"
    })
    void 같은_경로이거나_한쪽이_다른_쪽의_하위_경로면_겹친다(String unresolved, String path, boolean covered) {
        assertThat(new UnresolvedPaths(List.of(unresolved)).covers(path)).isEqualTo(covered);
    }

    @Test
    void null_항목은_아무_경로도_가리키지_않지만_미확인_항목으로는_센다() {
        UnresolvedPaths paths = new UnresolvedPaths(Arrays.asList((String) null));

        assertThat(paths.covers("announcement.name")).isFalse();
        assertThat(paths.isEmpty()).isFalse();
        assertThat(new UnresolvedPaths(List.of()).isEmpty()).isTrue();
    }

    @Test
    void 미확인_경로와_겹치면_주어진_사유로_거절한다() {
        UnresolvedPaths paths = new UnresolvedPaths(List.of("$.schedules[0]"));

        assertThatThrownBy(() -> paths.verifyResolved("schedules[0]", "미확인 일반 일정은 적용할 수 없습니다."))
                .isInstanceOf(AdminDataInvalidException.class).hasMessage("미확인 일반 일정은 적용할 수 없습니다.");
        assertThatCode(() -> paths.verifyResolved("schedules[1]", "미확인 일반 일정은 적용할 수 없습니다."))
                .doesNotThrowAnyException();
    }
}

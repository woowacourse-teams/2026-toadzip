package com.toadzip.backend.ingest.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class SourceRefinementFailureTest {

    @ParameterizedTest
    @MethodSource("readableFailures")
    void 값_규칙_위반은_비밀을_가린_그_문구를_실패_사유로_남긴다(RuntimeException exception) {
        var failure = SourceRefinementFailure.of("LH:1", exception);

        assertThat(failure.detail()).isEqualTo("일정 종료가 시작보다 빠릅니다. serviceKey=[REDACTED]");
    }

    static Stream<RuntimeException> readableFailures() {
        String message = "일정 종료가 시작보다 빠릅니다. serviceKey=abc";
        return Stream.of(new AdminDataInvalidException(message), new IllegalArgumentException(message));
    }

    @Test
    void 저장_실패는_SQL과_입력값을_노출하지_않고_길이_초과를_구분한다() {
        var error = new RuntimeException("insert into announcements", new java.sql.SQLException("비공개", "22001"));

        assertThat(SourceRefinementFailure.of("LH:1", error).detail())
                .contains("저장", "길이", "22001").doesNotContain("insert", "비공개");
    }

    @Test
    void 그_밖의_실패는_내부_문구_대신_안내_문구를_남긴다() {
        var failure = SourceRefinementFailure.of("LH:1", new IllegalStateException("select * from announcement"));

        assertThat(failure.detail()).isEqualTo("원천 정제를 완료하지 못했습니다. 원천을 확인한 뒤 기관 수집을 다시 실행하세요.");
    }
}

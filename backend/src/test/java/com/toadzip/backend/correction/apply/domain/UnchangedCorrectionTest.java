package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class UnchangedCorrectionTest {

    private static final List<List<String>> NO_CHANGES = List.of(List.of(), List.of(), List.of());

    @Test
    void 공개_요청도_변경도_관측_시각_갱신도_없으면_변경_없음이다() {
        assertThat(UnchangedCorrection.isUnchanged(false, false, NO_CHANGES, () -> false)).isTrue();
    }

    @Test
    void 미확정_공고_공개_요청은_변경이다() {
        assertThat(UnchangedCorrection.isUnchanged(true, false, NO_CHANGES, () -> false)).isFalse();
    }

    @Test
    void 공급표가_바뀌면_변경이다() {
        assertThat(UnchangedCorrection.isUnchanged(false, true, NO_CHANGES, () -> false)).isFalse();
    }

    @Test
    void 어느_종류든_변경_목록이_하나라도_있으면_변경이고_관측_시각은_묻지_않는다() {
        AtomicBoolean asked = new AtomicBoolean();

        boolean unchanged = UnchangedCorrection.isUnchanged(false, false,
                List.of(List.of(), List.of("일정"), List.of()), () -> asked.getAndSet(true));

        assertThat(unchanged).isFalse();
        assertThat(asked).isFalse();
    }

    @Test
    void 값이_같아도_주택형_관측_시각을_앞당기면_변경이다() {
        assertThat(UnchangedCorrection.isUnchanged(false, false, NO_CHANGES, () -> true)).isFalse();
    }
}

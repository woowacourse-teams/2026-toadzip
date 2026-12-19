package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

class CorrectionDocumentTest {

    private static final String SCHEMA = "admin-announcement-import/v1";

    private static void verify(String schema, boolean hasSource, int schedules, int attachments, int unresolved,
            BooleanSupplier withinSizeLimit) {
        CorrectionDocument.verify(schema, hasSource, items(schedules), items(attachments), items(unresolved),
                withinSizeLimit);
    }

    private static List<Object> items(int count) {
        return Collections.nCopies(count, new Object());
    }

    private static void assertRejected(boolean hasSource, int schedules, int attachments, int unresolved,
            boolean withinSizeLimit, String reason) {
        assertThatThrownBy(() -> verify(SCHEMA, hasSource, schedules, attachments, unresolved, () -> withinSizeLimit))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(reason);
    }

    @Test
    void 스키마_버전과_출처가_있고_크기와_목록_개수가_한도_안이면_받는다() {
        assertThatCode(() -> verify(SCHEMA, true, 100, 100, 200, () -> true)).doesNotThrowAnyException();
    }

    @Test
    void 없는_목록은_비어_있는_것으로_보고_받는다() {
        assertThatCode(() -> CorrectionDocument.verify(SCHEMA, true, null, null, null, () -> true))
                .doesNotThrowAnyException();
    }

    @Test
    void 스키마_버전이_다르면_크기를_재지_않고_거절한다() {
        AtomicBoolean measured = new AtomicBoolean();

        assertThatThrownBy(() -> verify("other/v1", true, 0, 0, 0, () -> measured.getAndSet(true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("admin-announcement-import/v1 형식의 공고 JSON을 넣어 주세요.");
        assertThat(measured).isFalse();
    }

    @Test
    void 크기_한도를_넘으면_출처가_없는_것보다_먼저_거절한다() {
        assertRejected(false, 0, 0, 0, false, "공고 JSON은 UTF-8 기준 1,000,000바이트 이하여야 합니다.");
    }

    @Test
    void 공식_출처가_없으면_거절한다() {
        assertRejected(false, 0, 0, 0, true, "공식 출처 source를 입력하세요.");
    }

    @Test
    void 일정_첨부는_100개_미확인_항목은_200개를_넘으면_거절한다() {
        assertRejected(true, 101, 0, 0, true, "공고 JSON 목록이 허용 개수를 초과합니다: 100");
        assertRejected(true, 0, 101, 0, true, "공고 JSON 목록이 허용 개수를 초과합니다: 100");
        assertRejected(true, 0, 0, 201, true, "공고 JSON 목록이 허용 개수를 초과합니다: 200");
    }
}

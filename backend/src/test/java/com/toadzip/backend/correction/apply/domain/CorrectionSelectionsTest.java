package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.correction.apply.domain.CorrectionSelections.Kind;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CorrectionSelectionsTest {

    private record Item(Long id) { }

    private static final List<String> VALUES = List.of("첫째", "둘째");

    private static CorrectionSelections selections(Kind kind, String... unresolved) {
        return new CorrectionSelections(kind, new UnresolvedPaths(List.of(unresolved)));
    }

    private static void assertRejected(Runnable call, String reason) {
        assertThatThrownBy(call::run).isInstanceOf(IllegalArgumentException.class).hasMessage(reason);
    }

    @Test
    void 고른_번호의_JSON_항목을_돌려준다() {
        assertThat(selections(Kind.SCHEDULE).input(VALUES, 1)).isEqualTo("둘째");
    }

    @Test
    void 목록이_없거나_번호가_목록_밖이거나_빈_항목이면_거절한다() {
        String reason = "선택한 JSON 항목이 없거나 중복되었습니다.";

        assertRejected(() -> selections(Kind.SCHEDULE).input(null, 0), reason);
        assertRejected(() -> selections(Kind.SCHEDULE).input(VALUES, -1), reason);
        assertRejected(() -> selections(Kind.SCHEDULE).input(VALUES, 2), reason);
        assertRejected(() -> selections(Kind.SCHEDULE).input(Arrays.asList("첫째", null), 1), reason);
    }

    @Test
    void 같은_JSON_항목을_두_번_고르면_거절한다() {
        CorrectionSelections selections = selections(Kind.ATTACHMENT);
        selections.input(VALUES, 0);

        assertRejected(() -> selections.input(VALUES, 0), "선택한 JSON 항목이 없거나 중복되었습니다.");
    }

    @Test
    void 미확인_항목은_종류에_맞는_사유로_거절한다() {
        assertRejected(() -> selections(Kind.SCHEDULE, "$.schedules[0]").input(VALUES, 0),
                "미확인 일반 일정은 적용할 수 없습니다.");
        assertRejected(() -> selections(Kind.ATTACHMENT, "attachments").input(VALUES, 1), "미확인 첨부파일은 적용할 수 없습니다.");
    }

    @Test
    void 번호가_목록_밖이면_미확인보다_먼저_거절한다() {
        assertRejected(() -> selections(Kind.SCHEDULE, "schedules").input(VALUES, 5), "선택한 JSON 항목이 없거나 중복되었습니다.");
    }

    @Test
    void 공고의_지금_항목_중_고른_기존_항목을_돌려준다() {
        List<Item> known = List.of(new Item(10L), new Item(11L));

        assertThat(selections(Kind.SCHEDULE).existing(known, Item::id, 11L)).isEqualTo(new Item(11L));
    }

    @Test
    void 공고에_없는_기존_항목은_종류에_맞는_사유로_거절한다() {
        List<Item> known = List.of(new Item(10L));

        assertRejected(() -> selections(Kind.SCHEDULE).existing(known, Item::id, 99L), "현재 공고에 속한 일반 일정을 선택하세요.");
        assertRejected(() -> selections(Kind.ATTACHMENT).existing(known, Item::id, 99L), "현재 공고에 속한 첨부파일을 선택하세요.");
    }

    @Test
    void 같은_기존_항목에_입력을_둘_고르면_종류에_맞는_사유로_거절한다() {
        List<Item> known = List.of(new Item(10L));
        CorrectionSelections schedules = selections(Kind.SCHEDULE);
        CorrectionSelections attachments = selections(Kind.ATTACHMENT);
        schedules.existing(known, Item::id, 10L);
        attachments.existing(known, Item::id, 10L);

        assertRejected(() -> schedules.existing(known, Item::id, 10L), "하나의 일정에 여러 입력을 적용할 수 없습니다.");
        assertRejected(() -> attachments.existing(known, Item::id, 10L), "하나의 첨부에 여러 입력을 적용할 수 없습니다.");
    }
}

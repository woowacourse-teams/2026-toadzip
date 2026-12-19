package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SupplyCorrectionRecordTest {

    private static final long ANNOUNCEMENT_ID = 3L;
    private static final String REQUEST_HASH = "a".repeat(64);

    private final SupplyCorrectionRecord applied = new SupplyCorrectionRecord(UUID.randomUUID(), ANNOUNCEMENT_ID,
            REQUEST_HASH, 10L, 2L);

    @Test
    void 같은_공고와_같은_변경_내용으로_다시_들어온_적용은_통과한다() {
        assertThatCode(() -> applied.verifyReplay(ANNOUNCEMENT_ID, REQUEST_HASH)).doesNotThrowAnyException();
    }

    @Test
    void 다른_공고나_다른_변경_내용이면_거절한다() {
        assertThatThrownBy(() -> applied.verifyReplay(ANNOUNCEMENT_ID + 1, REQUEST_HASH))
                .isInstanceOf(AdminDataConflictException.class)
                .hasMessage("같은 작업 번호에 다른 변경 내용이 있습니다. 새 미리보기를 만드세요.");
        assertThatThrownBy(() -> applied.verifyReplay(ANNOUNCEMENT_ID, "b".repeat(64)))
                .isInstanceOf(AdminDataConflictException.class)
                .hasMessage("같은 작업 번호에 다른 변경 내용이 있습니다. 새 미리보기를 만드세요.");
    }
}

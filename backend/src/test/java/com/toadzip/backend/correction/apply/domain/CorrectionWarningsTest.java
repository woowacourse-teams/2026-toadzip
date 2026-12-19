package com.toadzip.backend.correction.apply.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CorrectionWarningsTest {

    private static final String KEPT = "공급표를 보내면 그 공급표에 없는 주택형·공급대상은 지우고, JSON에 없는 일정·첨부파일은 유지합니다. ";
    private static final UnresolvedPaths NONE = new UnresolvedPaths(List.of());

    @Test
    void 이미_공개된_공고는_새_공고_알림을_만들지_않는다고_안내한다() {
        assertThat(CorrectionWarnings.of(true, false, false, List.of(), NONE))
                .containsExactly(KEPT + "새 공고·신규 공고 알림을 만들지 않습니다.");
    }

    @Test
    void 미확정_공고를_공개하면_사용자에게_보이고_알림이_나간다고_안내한다() {
        assertThat(CorrectionWarnings.of(false, true, false, List.of(), NONE))
                .containsExactly(KEPT + "미확정 공고를 공개합니다. 적용하면 사용자에게 보이고 신규 공고 알림이 나갑니다.");
    }

    @Test
    void 공개를_요청하지_않은_미확정_공고는_보이지_않는다고_안내한다() {
        assertThat(CorrectionWarnings.of(false, false, false, List.of(), NONE))
                .containsExactly(KEPT + "미확정 공고입니다. 공개를 요청하지 않았으므로 적용해도 사용자에게 보이지 않습니다.");
    }

    @Test
    void 공개_상태_확인된_접수_일정_단지명_변경_미확인_항목_순으로_안내한다() {
        List<String> warnings = CorrectionWarnings.of(true, false, true, List.of("단지명을 바꿉니다: 가람"),
                new UnresolvedPaths(Arrays.asList((String) null)));

        assertThat(warnings).containsExactly(
                KEPT + "새 공고·신규 공고 알림을 만들지 않습니다.",
                "단지·순위별로 확인된 접수 일정은 유지합니다. JSON의 일반 일정은 해당 확인 기록을 대신하지 않습니다.",
                "단지명을 바꿉니다: 가람",
                "추출 자료에 미확인 항목이 있습니다. 미확인 값은 적용하지 말고 원문을 다시 확인하세요.");
    }
}

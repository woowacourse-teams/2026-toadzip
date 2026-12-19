package com.toadzip.backend.correction.apply.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * PDF 보정 미리보기에서 관리자에게 보일 안내 문구를 고른다. 공고 공개 상태 안내, 확인된 접수 일정 안내, 단지명 변경 안내, 미확인 항목
 * 안내 순이다.
 */
public final class CorrectionWarnings {

    private static final String KEPT = "공급표를 보내면 그 공급표에 없는 주택형·공급대상은 지우고, JSON에 없는 일정·첨부파일은 유지합니다. ";

    private CorrectionWarnings() {
    }

    /**
     * @param published             이미 공개된 공고인지
     * @param publishes             이 보정이 미확정 공고를 공개하는지
     * @param scheduleReviewed      단지·순위별 접수 일정을 확인한 기록이 있는지
     * @param complexRenameWarnings 단지명 변경 안내
     */
    public static List<String> of(boolean published, boolean publishes, boolean scheduleReviewed,
            List<String> complexRenameWarnings, UnresolvedPaths unresolved) {
        List<String> warnings = new ArrayList<>();
        warnings.add(publicationWarning(published, publishes));
        if (scheduleReviewed) {
            warnings.add("단지·순위별로 확인된 접수 일정은 유지합니다. JSON의 일반 일정은 해당 확인 기록을 대신하지 않습니다.");
        }
        warnings.addAll(complexRenameWarnings);
        if (!unresolved.isEmpty()) {
            warnings.add("추출 자료에 미확인 항목이 있습니다. 미확인 값은 적용하지 말고 원문을 다시 확인하세요.");
        }
        return warnings;
    }

    private static String publicationWarning(boolean published, boolean publishes) {
        if (published) {
            return KEPT + "새 공고·신규 공고 알림을 만들지 않습니다.";
        }
        if (publishes) {
            return KEPT + "미확정 공고를 공개합니다. 적용하면 사용자에게 보이고 신규 공고 알림이 나갑니다.";
        }
        return KEPT + "미확정 공고입니다. 공개를 요청하지 않았으므로 적용해도 사용자에게 보이지 않습니다.";
    }
}

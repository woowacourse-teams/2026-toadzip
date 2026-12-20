package com.toadzip.backend.correction.apply.domain;

import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.correction.apply.domain.CorrectionSelections.Kind;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.housing.domain.HousingComplex;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * 공고문(PDF) 보정 한 건. 넣은 공고 JSON을 받을 수 있는지, 추출 자료가 미확인으로 남긴 값을 적용하지 않는지, 미확정 공고를 공개하는지,
 * 저장할 변경이 없는지와 관리자에게 보일 안내를 정한다. 도메인은 요청 DTO를 모르므로 서비스가 문서의 형식 사실과 비교 결과만 넘긴다.
 */
public final class PdfCorrection {

    private static final String SCHEMA_VERSION = "admin-announcement-import/v1";
    private static final String KEPT = "공급표를 보내면 그 공급표에 없는 주택형·공급대상은 지우고, JSON에 없는 일정·첨부파일은 유지합니다. ";

    private final UnresolvedPaths unresolved;
    private final boolean published;
    private final boolean publishes;

    private PdfCorrection(UnresolvedPaths unresolved, boolean published, boolean publishes) {
        this.unresolved = unresolved;
        this.published = published;
        this.publishes = publishes;
    }

    /**
     * 넣은 공고 JSON의 형식 사실. 목록은 없으면 null이고 비어 있는 것으로 본다. unresolvedPaths는 미확인 항목마다 경로 하나(경로가 없는
     * 항목은 null)다. withinSizeLimit은 스키마 버전이 맞을 때만 묻는다.
     */
    public record Document(String schemaVersion, boolean hasSource, List<?> schedules, List<?> attachments,
            List<String> unresolvedPaths, BooleanSupplier withinSizeLimit) {
    }

    /**
     * 받을 수 있는 문서인지 스키마 버전, 크기, 출처, 목록 개수 순으로 확인하고 보정 한 건을 만든다. 공개는 관리자가 요청했고 아직 공개되지
     * 않은 공고에만 한다.
     */
    public static PdfCorrection of(Document document, boolean publishRequested, boolean published) {
        if (!SCHEMA_VERSION.equals(document.schemaVersion())) {
            throw new AdminDataInvalidException("admin-announcement-import/v1 형식의 공고 JSON을 넣어 주세요.");
        }
        if (!document.withinSizeLimit().getAsBoolean()) {
            throw new AdminDataInvalidException("공고 JSON은 UTF-8 기준 1,000,000바이트 이하여야 합니다.");
        }
        if (!document.hasSource()) {
            throw new AdminDataInvalidException("공식 출처 source를 입력하세요.");
        }
        verifyCount(document.schedules(), 100);
        verifyCount(document.attachments(), 100);
        verifyCount(document.unresolvedPaths(), 200);
        List<String> paths = document.unresolvedPaths() == null ? List.of() : document.unresolvedPaths();
        return new PdfCorrection(new UnresolvedPaths(paths), published, publishRequested && !published);
    }

    private static void verifyCount(List<?> values, int maximum) {
        if (values != null && values.size() > maximum) {
            throw new AdminDataInvalidException("공고 JSON 목록이 허용 개수를 초과합니다: " + maximum);
        }
    }

    /** 이 보정이 고른 기본정보 항목을 확인한다. 미확인 경로의 값은 적용할 수 없다. */
    public CorrectionFields fields() {
        return new CorrectionFields(unresolved);
    }

    /** 이 보정이 고른 일정·첨부 항목을 확인한다. 미확인 항목은 고를 수 없다. */
    public CorrectionSelections selections(Kind kind) {
        return new CorrectionSelections(kind, unresolved);
    }

    /** 이 보정이 미확정 공고를 공개하는지. */
    public boolean publishes() {
        return publishes;
    }

    /**
     * 공개하는 보정이면 남는 주택형이 이을 단지로 공개 조건({@link Announcement#confirmsComplex})을 미리 본다. 공개하지 않으면 단지를
     * 읽지 않는다. 보낸 연결이 조건에 맞지 않는 값 오류라 400으로 거절한다. 미리본 뒤 단지 상태가 바뀌어 적용 때 같은 조건이 깨지면
     * {@link Announcement#publish}가 409로 거절한다.
     */
    public void verifyPublishable(Supplier<Collection<HousingComplex>> plannedComplexes) {
        if (publishes && !Announcement.confirmsComplex(plannedComplexes.get())) {
            throw new AdminDataInvalidException("공개하려면 주택형을 삭제되지 않은 단지에 연결해야 합니다.");
        }
    }

    /**
     * 이 보정이 바꾸는 값. supplyConfirmation은 공급표가 바뀔 때 그 공급 미리보기의 확인 토큰(안 바뀌면 null)이고, 나머지는 항목마다
     * 바뀌는 기본정보·일정·첨부·주택형 값·단지명 목록이다. '변경 없음' 판단과 확인 토큰이 모두 이 값 하나를 본다.
     */
    public record Changes(String supplyConfirmation, List<?> fields, List<?> schedules, List<?> attachments,
            List<?> housingTypes, List<?> complexRenames) {

        boolean any() {
            return supplyConfirmation != null || !fields.isEmpty() || !schedules.isEmpty() || !attachments.isEmpty()
                    || !housingTypes.isEmpty() || !complexRenames.isEmpty();
        }
    }

    /**
     * 확인 토큰을 만들 값. 미리보기와 적용이 같은 요청·변경·공개 여부를 보는지 이 값의 해시로 확인한다.
     */
    public List<Object> confirmationContents(Object request, Changes changes) {
        String supply = changes.supplyConfirmation() == null ? "" : changes.supplyConfirmation();
        return List.of(request, changes.fields(), changes.schedules(), changes.attachments(), supply,
                changes.housingTypes(), publishes, changes.complexRenames());
    }

    /**
     * 저장할 변경이 하나도 없는지. 공고문과 지금 값이 같으면 거절하지 않고 '변경 없음'으로 끝낸다(사용자 결정). 공개하는 보정은 변경이다.
     *
     * @param advancesObservation 값은 같아도 주택형에 반영한 공고 게시 시각을 앞으로 옮기는지
     */
    public boolean unchanged(Changes changes, boolean advancesObservation) {
        return !publishes && !changes.any() && !advancesObservation;
    }

    /**
     * 미리보기에서 관리자에게 보일 안내. 공고 공개 상태 안내, 확인된 접수 일정 안내, 단지명 변경 안내, 미확인 항목 안내 순이다.
     *
     * @param scheduleReviewed 단지·순위별 접수 일정을 확인한 기록이 있는지
     * @param complexRenameWarnings 단지명 변경 안내
     */
    public List<String> warnings(boolean scheduleReviewed, List<String> complexRenameWarnings) {
        List<String> warnings = new ArrayList<>();
        warnings.add(publicationWarning());
        if (scheduleReviewed) {
            warnings.add("단지·순위별로 확인된 접수 일정은 유지합니다. JSON의 일반 일정은 해당 확인 기록을 대신하지 않습니다.");
        }
        warnings.addAll(complexRenameWarnings);
        if (!unresolved.isEmpty()) {
            warnings.add("추출 자료에 미확인 항목이 있습니다. 미확인 값은 적용하지 말고 원문을 다시 확인하세요.");
        }
        return warnings;
    }

    private String publicationWarning() {
        if (published) {
            return KEPT + "새 공고·신규 공고 알림을 만들지 않습니다.";
        }
        if (publishes) {
            return KEPT + "미확정 공고를 공개합니다. 적용하면 사용자에게 보이고 신규 공고 알림이 나갑니다.";
        }
        return KEPT + "미확정 공고입니다. 공개를 요청하지 않았으므로 적용해도 사용자에게 보이지 않습니다.";
    }
}

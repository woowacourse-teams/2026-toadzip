package com.toadzip.backend.correction.apply.domain;

import java.util.HashSet;
import java.util.Set;

/**
 * 보정 요청이 고른 기본정보 항목을 확인한다. 지원하는 항목을 한 번씩만 고를 수 있고, 항목마다 공고 JSON의 정해진 경로에서 정해진
 * 모양의 값(접수처는 목록, 나머지는 단일 값)을 읽으며, 추출 자료가 미확인으로 남긴 경로는 적용할 수 없다. 요청 하나마다 만든다.
 */
public final class CorrectionFields {

    /** 접수처는 목록 전체를 한 항목으로 바꾼다. 화면이 지금 접수처에 고른 PDF 값을 합친 목록을 보낸다. */
    private static final String RECEPTION_PLACES = "receptionPlaces";
    private static final Set<String> FIELDS = Set.of("name", "rentalType", "recruitmentType", "agencyCode",
            "postedDate", "applicationStartDate", "applicationEndDate", "winnerAnnouncementDate", "originalUrl",
            RECEPTION_PLACES);

    /** 공고 JSON에서 읽은 값의 모양. MISSING은 값이 없거나 null이다. */
    public enum ValueShape { MISSING, SINGLE, LIST, OBJECT }

    private final UnresolvedPaths unresolved;
    private final Set<String> selected = new HashSet<>();

    public CorrectionFields(UnresolvedPaths unresolved) {
        this.unresolved = unresolved;
    }

    /** 고른 항목을 읽을 공고 JSON 경로. 지원하지 않거나 이미 고른 항목이면 거절한다. */
    public String inputPath(String field) {
        if (!FIELDS.contains(field) || !selected.add(field)) {
            throw new IllegalArgumentException("지원하지 않거나 중복된 기본정보 항목입니다: " + field);
        }
        return pathOf(field);
    }

    /** 고른 항목의 값을 적용할 수 있는지 확인한다. 값이 없거나 모양이 다르거나 미확인 경로면 거절한다. */
    public void verifyReadable(String field, ValueShape shape) {
        String path = pathOf(field);
        if (shape != expectedShape(field) || unresolved.covers(path)) {
            throw new IllegalArgumentException("미확인 항목은 적용할 수 없습니다: " + path);
        }
    }

    private static String pathOf(String field) {
        if (field.equals(RECEPTION_PLACES)) {
            return field;
        }
        if (field.equals("originalUrl")) {
            return "source.originalUrl";
        }
        return "announcement." + field;
    }

    private static ValueShape expectedShape(String field) {
        if (field.equals(RECEPTION_PLACES)) {
            return ValueShape.LIST;
        }
        return ValueShape.SINGLE;
    }
}

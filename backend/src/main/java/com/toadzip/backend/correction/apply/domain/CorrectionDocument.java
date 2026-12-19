package com.toadzip.backend.correction.apply.domain;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * PDF 보정에 넣은 공고 JSON이 받을 수 있는 문서인지 확인한다. 도메인은 요청 DTO를 모르므로 서비스가 문서의 형식 사실만 넘긴다.
 */
public final class CorrectionDocument {

    private static final String SCHEMA_VERSION = "admin-announcement-import/v1";

    private CorrectionDocument() {
    }

    /**
     * 스키마 버전, 크기, 출처, 목록 개수 순으로 본다. withinSizeLimit은 스키마 버전이 맞을 때만 묻는다. 없는 목록은 비어 있는 것으로 본다.
     *
     * @param schedules  일반 일정 목록
     * @param attachments 첨부파일 목록
     * @param unresolved 미확인 항목 목록
     */
    public static void verify(String schemaVersion, boolean hasSource, List<?> schedules, List<?> attachments,
            List<?> unresolved, BooleanSupplier withinSizeLimit) {
        if (!SCHEMA_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("admin-announcement-import/v1 형식의 공고 JSON을 넣어 주세요.");
        }
        if (!withinSizeLimit.getAsBoolean()) {
            throw new IllegalArgumentException("공고 JSON은 UTF-8 기준 1,000,000바이트 이하여야 합니다.");
        }
        if (!hasSource) {
            throw new IllegalArgumentException("공식 출처 source를 입력하세요.");
        }
        verifyCount(schedules, 100);
        verifyCount(attachments, 100);
        verifyCount(unresolved, 200);
    }

    private static void verifyCount(List<?> values, int maximum) {
        if (values != null && values.size() > maximum) {
            throw new IllegalArgumentException("공고 JSON 목록이 허용 개수를 초과합니다: " + maximum);
        }
    }
}

package com.toadzip.backend.correction.apply.domain;

import java.util.function.BooleanSupplier;

/**
 * PDF 보정에 넣은 공고 JSON이 받을 수 있는 문서인지 그 형식 사실로 확인한다. 개수는 목록이 없으면 0이다.
 *
 * @param schemaVersion   문서가 밝힌 스키마 버전
 * @param hasSource       공식 출처(source)가 있는지
 * @param scheduleCount   일반 일정 수
 * @param attachmentCount 첨부파일 수
 * @param unresolvedCount 미확인 항목 수
 */
public record CorrectionDocument(String schemaVersion, boolean hasSource, int scheduleCount, int attachmentCount,
        int unresolvedCount) {

    private static final String SCHEMA_VERSION = "admin-announcement-import/v1";

    /** 스키마 버전, 크기, 출처, 목록 개수 순으로 본다. withinSizeLimit은 스키마 버전이 맞을 때만 묻는다. */
    public void verify(BooleanSupplier withinSizeLimit) {
        if (!SCHEMA_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("admin-announcement-import/v1 형식의 공고 JSON을 넣어 주세요.");
        }
        if (!withinSizeLimit.getAsBoolean()) {
            throw new IllegalArgumentException("공고 JSON은 UTF-8 기준 1,000,000바이트 이하여야 합니다.");
        }
        if (!hasSource) {
            throw new IllegalArgumentException("공식 출처 source를 입력하세요.");
        }
        verifyCount(scheduleCount, 100);
        verifyCount(attachmentCount, 100);
        verifyCount(unresolvedCount, 200);
    }

    private static void verifyCount(int count, int maximum) {
        if (count > maximum) {
            throw new IllegalArgumentException("공고 JSON 목록이 허용 개수를 초과합니다: " + maximum);
        }
    }
}

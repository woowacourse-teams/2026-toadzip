package com.toadzip.backend.ingest.domain;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.sql.SQLException;

/** 실행 보고서에 보존하는 실패 원천. 내부 SQL·스택 대신 관리자가 확인할 설명만 담는다. */
public record SourceRefinementFailure(String sourceKey, String detail) {

    public static SourceRefinementFailure of(String sourceKey, RuntimeException failure) {
        String detail = "원천 정제를 완료하지 못했습니다. 원천을 확인한 뒤 기관 수집을 다시 실행하세요.";
        Throwable cause = failure;
        for (int depth = 0; depth < 10 && cause != null; depth++) {
            if (cause instanceof SQLException sql) {
                return new SourceRefinementFailure(sourceKey, storageFailure(sql.getSQLState()));
            }
            cause = cause.getCause();
        }
        boolean readable = failure instanceof IllegalArgumentException || failure instanceof AdminDataInvalidException;
        if (readable && failure.getMessage() != null) {
            detail = failure.getMessage().replaceAll("(?i)(serviceKey\\s*=\\s*)[^\\s&,]+", "$1[REDACTED]");
        }
        return new SourceRefinementFailure(sourceKey, detail.substring(0, Math.min(detail.length(), 1000)));
    }

    // SQL과 바인딩 값은 노출하지 않고 DB가 보낸 표준 상태만 해석한다.
    private static String storageFailure(String state) {
        String reason = switch (state) {
            case "22001" -> "입력값이 허용 길이를 초과했습니다 (22001).";
            case "22003" -> "숫자가 허용 범위를 벗어났습니다 (22003).";
            case "23502" -> "필수 값이 비어 있습니다 (23502).";
            case "23503" -> "참조하는 데이터가 없습니다 (23503).";
            case "23505" -> "고유해야 하는 값이 중복됐습니다 (23505).";
            case "23514" -> "값이 저장 조건에 맞지 않습니다 (23514).";
            case null, default -> "서버 로그에서 원천 식별자로 원인을 확인하세요.";
        };
        return "공고 저장 오류로 원천 정제를 완료하지 못했습니다. " + reason;
    }
}

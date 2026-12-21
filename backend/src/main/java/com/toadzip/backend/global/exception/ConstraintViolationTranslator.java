package com.toadzip.backend.global.exception;

import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * DB 제약 위반을 그 제약을 둔 기능의 거절 사유로 바꾼다. 제약 이름과 안내 문구는 기능이 알고, 공통 오류 처리는 바꾼 결과만 응답한다.
 * 자기 제약이 아니면 빈 값을 돌려준다.
 */
public interface ConstraintViolationTranslator {

    Optional<BusinessException> translate(DataIntegrityViolationException violation);
}

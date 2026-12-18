package com.toadzip.backend.writeownership.controller;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 수집·정제와 같은 데이터를 고치는 관리자 쓰기 핸들러. 요청 검증을 지난 뒤 쓰기 소유권을 잡고 핸들러가 끝나면 놓는다.
 * 수집·정제가 소유권을 쥐고 있으면 409 INGEST_ALREADY_RUNNING으로 거부한다.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface WriteLocked {
}

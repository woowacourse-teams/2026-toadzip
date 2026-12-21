package com.toadzip.backend.global.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 로그인한 회원 번호를 `long`/`Long` 인자로 받는다. 회원은 소셜 로그인 세션(`ROLE_USER`)이고 관리자도 회원이다.
 * 로그인했지만 회원이 아닌 세션은 지금 HTTP로 들어올 수 없지만, 들어오면 비회원으로 넘기지 않고 403으로 거절한다.
 */
@Target(ElementType.PARAMETER)
@Retention(RetentionPolicy.RUNTIME)
public @interface LoginUser {

    /** false면 로그인하지 않은 요청에 `null`을 넘긴다. 이때 인자 타입은 `Long`이어야 한다. */
    boolean required() default true;
}

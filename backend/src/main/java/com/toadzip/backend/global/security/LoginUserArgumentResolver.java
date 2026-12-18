package com.toadzip.backend.global.security;

import java.security.Principal;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** 요청의 로그인 정보에서 회원 번호를 꺼낸다. 로그인하지 않은 요청(익명 포함)은 요청 주체가 없다. */
public class LoginUserArgumentResolver implements HandlerMethodArgumentResolver {

    private static final String MEMBER_AUTHORITY = "ROLE_USER";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        Class<?> type = parameter.getParameterType();
        return parameter.hasParameterAnnotation(LoginUser.class) && (type == long.class || type == Long.class);
    }

    @Override
    public Long resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
            NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
        boolean required = parameter.getParameterAnnotation(LoginUser.class).required();
        if (!required && parameter.getParameterType() == long.class) {
            throw new IllegalStateException("@LoginUser(required = false)는 비회원에 null을 넘기므로 Long 인자에만 붙인다: "
                    + parameter.getMethod());
        }
        Principal principal = webRequest.getUserPrincipal();
        if (!(principal instanceof Authentication authentication) || !authentication.isAuthenticated()) {
            if (required) {
                throw LoginUserException.missing();
            }
            return null;
        }
        if (!isMember(authentication)) {
            throw LoginUserException.notMember();
        }
        return memberIdOf(authentication);
    }

    private boolean isMember(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> MEMBER_AUTHORITY.equals(authority.getAuthority()));
    }

    private long memberIdOf(Authentication authentication) {
        try {
            long id = Long.parseLong(authentication.getName());
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException ignored) {
            // 회원 세션 이름은 로그인 성공 처리가 회원 번호로 넣는다. 숫자가 아니면 회원으로 보지 않는다.
        }
        throw LoginUserException.notMember();
    }
}

package com.toadzip.backend.global.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.context.request.ServletWebRequest;

class LoginUserArgumentResolverTest {

    private final LoginUserArgumentResolver resolver = new LoginUserArgumentResolver();

    @Test
    void 회원_세션이면_회원_번호를_넘긴다() {
        Long userId = resolve("required", loggedIn("42", "ROLE_USER"));

        assertThat(userId).isEqualTo(42L);
    }

    @Test
    void 관리자도_회원이므로_회원_번호를_넘긴다() {
        Long userId = resolve("required", loggedIn("7", "ROLE_USER", "ROLE_ADMIN"));

        assertThat(userId).isEqualTo(7L);
    }

    @Test
    void 로그인_선택이면_로그인하지_않은_요청에_null을_넘긴다() {
        Long userId = resolve("optional", new MockHttpServletRequest());

        assertThat(userId).isNull();
    }

    @Test
    void 로그인_필수인데_로그인하지_않았으면_인증_필요로_거절한다() {
        assertThatThrownBy(() -> resolve("required", new MockHttpServletRequest()))
                .isInstanceOfSatisfying(LoginUserException.class,
                        exception -> assertThat(exception.errorCode().status()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }

    @Test
    void 로그인_선택이어도_회원이_아닌_로그인은_비회원으로_넘기지_않고_거절한다() {
        assertThatThrownBy(() -> resolve("optional", loggedIn("scheduler", "ROLE_ADMIN")))
                .isInstanceOfSatisfying(LoginUserException.class,
                        exception -> assertThat(exception.errorCode().status()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void 회원_권한이어도_이름이_양수_회원_번호가_아니면_거절한다() {
        for (String name : List.of("abc", "0", "-1")) {
            assertThatThrownBy(() -> resolve("required", loggedIn(name, "ROLE_USER")))
                    .isInstanceOfSatisfying(LoginUserException.class,
                            exception -> assertThat(exception.errorCode().status()).isEqualTo(HttpStatus.FORBIDDEN));
        }
    }

    @Test
    void 로그인_선택을_primitive_long에_붙이면_회원_요청에서도_바로_알린다() {
        assertThatThrownBy(() -> resolve("optionalPrimitive", loggedIn("42", "ROLE_USER")))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 어노테이션이_붙은_long과_Long_인자만_맡는다() {
        assertThat(resolver.supportsParameter(parameter("required"))).isTrue();
        assertThat(resolver.supportsParameter(parameter("optional"))).isTrue();
        assertThat(resolver.supportsParameter(parameter("notAnnotated"))).isFalse();
        assertThat(resolver.supportsParameter(parameter("wrongType"))).isFalse();
    }

    private Long resolve(String method, MockHttpServletRequest request) {
        return resolver.resolveArgument(parameter(method), null, new ServletWebRequest(request), null);
    }

    private static MockHttpServletRequest loggedIn(String name, String... authorities) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setUserPrincipal(UsernamePasswordAuthenticationToken.authenticated(name, null,
                Arrays.stream(authorities).map(SimpleGrantedAuthority::new).toList()));
        return request;
    }

    private static MethodParameter parameter(String method) {
        for (Method candidate : Handlers.class.getDeclaredMethods()) {
            if (candidate.getName().equals(method)) {
                return new MethodParameter(candidate, 0);
            }
        }
        throw new IllegalArgumentException(method);
    }

    @SuppressWarnings("unused")
    private static class Handlers {

        void required(@LoginUser long userId) {
        }

        void optional(@LoginUser(required = false) Long userId) {
        }

        void optionalPrimitive(@LoginUser(required = false) long userId) {
        }

        void notAnnotated(long userId) {
        }

        void wrongType(@LoginUser String userId) {
        }
    }
}

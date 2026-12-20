package com.toadzip.backend.global.config;

import org.springframework.context.ApplicationContext;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * MockMvc의 {@code csrf()} 후처리기는 공용 컨텍스트의 CSRF 필터 저장소를 세션 저장소를 쓰는 시험용 저장소로 바꿔 두고 되돌리지 않는다.
 * 실제 CSRF 쿠키를 주고받는 테스트는 컨텍스트를 새로 띄우지 않고 필터 저장소를 운영과 같은 쿠키 저장소 빈으로 되돌린 뒤 검증한다.
 */
public final class RealCsrfTokenRepository {

    private RealCsrfTokenRepository() {
    }

    public static void restore(ApplicationContext context) {
        CsrfTokenRepository repository = context.getBean(CsrfTokenRepository.class);
        FilterChainProxy filterChainProxy = context.getBean("springSecurityFilterChain", FilterChainProxy.class);
        filterChainProxy.getFilterChains().stream()
                .flatMap(chain -> chain.getFilters().stream())
                .filter(CsrfFilter.class::isInstance)
                .forEach(filter -> ReflectionTestUtils.setField(filter, "tokenRepository", repository));
    }
}

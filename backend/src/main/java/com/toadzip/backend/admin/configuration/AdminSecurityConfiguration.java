package com.toadzip.backend.admin.configuration;

import com.toadzip.backend.user.domain.AdminRole;
import com.toadzip.backend.global.security.JsonAccessDeniedHandler;
import com.toadzip.backend.global.security.JsonAuthenticationEntryPoint;
import com.toadzip.backend.global.security.SecurityErrorResponseWriter;
import com.toadzip.backend.global.security.UnregisteredApiAuthorizationManager;
import com.toadzip.backend.privacy.repository.PrivacyNoticeCatalog;
import com.toadzip.backend.user.configuration.SocialUserSessionFilter;
import com.toadzip.backend.user.configuration.SocialAuthorizationRequestRepository;
import com.toadzip.backend.user.configuration.SocialAuthorizationRequestResolver;
import com.toadzip.backend.user.repository.UserRepository;
import com.toadzip.backend.user.service.SocialLoginFailureHandler;
import com.toadzip.backend.user.service.SocialLoginSuccessHandler;
import jakarta.servlet.DispatcherType;
import java.util.List;
import java.util.Set;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class AdminSecurityConfiguration {

    /**
     * 로그인 없이 읽는(GET·HEAD) 사용자 API의 매핑 패턴. 컨트롤러 매핑 문자열과 똑같이 적고, MVC가 고른 매핑과 비교한다. 여기와 아래
     * 역할 규칙에 없는 API는 거절한다. 소셜 로그인 시작·콜백은 인가 전에 OAuth2 필터가 처리하므로 여기에 없다.
     */
    private static final Set<String> PUBLIC_GET_PATTERNS = Set.of(
            "/api/health",
            "/api/auth/csrf",
            "/api/v1/announcements",
            "/api/v1/announcements/{announcementId}",
            "/api/v1/announcements/{announcementId}/calendar.ics",
            "/api/v1/announcements/{announcementId}/attachments/{attachmentId}/content",
            "/api/v1/announcements/{announcementId}/past-results",
            "/api/v2/announcements/{announcementId}/eligibility-guide",
            "/api/v1/complexes",
            "/api/v1/complexes/{complexId}",
            "/api/v1/complexes/{complexId}/floor-plans",
            "/api/v1/complexes/{complexId}/street-view",
            "/api/v2/complexes/map",
            "/api/v1/regions",
            "/api/v1/search",
            "/api/v1/locations/search",
            "/api/v1/seo/pages/complexes/{complexId}",
            "/api/v1/seo/pages/announcements/{announcementId}",
            "/api/v1/seo/pages/regions/{regionCode}",
            "/api/v1/seo/pages/regions/{regionCode}/{rentalType}",
            "/api/v1/seo/sitemaps/{name}.xml",
            "/api/v1/privacy/notices/current",
            "/api/v1/privacy/notices/{key}/{version}",
            "/api/v1/privacy/analytics-context"
    );

    /** 로그인 없이 보내는 사용자 기록 API의 매핑 패턴. 비회원 신호를 모으거나 비회원만 부른다. */
    private static final Set<String> PUBLIC_POST_PATTERNS = Set.of(
            "/api/v1/announcements/{announcementId}/views",
            "/api/v1/notification-interest-events",
            "/api/v1/street-view/events",
            "/api/v1/feedback",
            "/api/v1/privacy/analytics/guest-context",
            "/api/v1/privacy/analytics/guest"
    );

    /** springdoc이 켜진 프로필(local)에서만 응답하고, 꺼진 프로필에서는 열어도 찾을 수 없음으로 답한다. */
    private static final String[] API_DOCUMENT_PATHS = {"/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**"};

    private final JsonAuthenticationEntryPoint jsonAuthenticationEntryPoint;
    private final JsonAccessDeniedHandler jsonAccessDeniedHandler;

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            SecurityContextRepository securityContextRepository,
            CookieCsrfTokenRepository csrfTokenRepository,
            ObjectProvider<ClientRegistrationRepository> registrations,
            ObjectProvider<OAuth2AuthorizedClientRepository> authorizedClients,
            SocialLoginSuccessHandler socialLoginSuccessHandler,
            SocialLoginFailureHandler socialLoginFailureHandler,
            UserRepository users,
            SecurityErrorResponseWriter errors,
            PrivacyNoticeCatalog notices,
            Clock clock,
            @Qualifier("requestMappingHandlerMapping") ObjectProvider<RequestMappingHandlerMapping> mappings
    ) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))
                .securityContext(context -> context.securityContextRepository(securityContextRepository))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
                        .sessionFixation(sessionFixation -> sessionFixation.changeSessionId())
                )
                .authorizeHttpRequests(authorize -> authorize
                        // 허용된 요청이 실패해 오류 화면으로 넘어갈 때 원래 상태 코드를 401로 가리지 않는다.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // 관리 포트는 배포 헬스체크와 메트릭 수집만 열고, 앞으로 노출할 다른 actuator는 등록해야 열린다.
                        .requestMatchers(EndpointRequest.to("health", "prometheus")).permitAll()
                        .requestMatchers(EndpointRequest.toAnyEndpoint()).denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/auth/csrf").permitAll()
                        .requestMatchers(HttpMethod.GET, API_DOCUMENT_PATHS).permitAll()
                        .requestMatchers(HttpMethod.HEAD, API_DOCUMENT_PATHS).permitAll()
                        .requestMatchers("/api/admin/**").hasRole(AdminRole.ADMIN.name())
                        .requestMatchers("/api/auth/me", "/api/auth/logout").hasRole("USER")
                        .requestMatchers("/api/v1/privacy/analytics/me").hasRole("USER")
                        .requestMatchers("/api/v2/me/eligibility-profile", "/api/v2/eligibility/**",
                                "/api/v2/announcements/*/basic-comparison",
                                "/api/v2/announcements/*/eligibility").hasRole("USER")
                        .requestMatchers("/api/v1/notification-subscriptions/**", "/api/v1/bookmarks/**").hasRole("USER")
                        .requestMatchers("/api/v1/notifications", "/api/v1/notifications/**",
                                "/api/v1/notification-push-devices", "/api/v1/notification-push-devices/**").hasRole("USER")
                        // 공개 API만 열고, 등록하지 않은 새 API는 로그인 여부와 상관없이 닫으며, 컨트롤러가 없는 경로는 404로 답한다.
                        .anyRequest().access(new UnregisteredApiAuthorizationManager(
                                mappings::getObject, PUBLIC_GET_PATTERNS, PUBLIC_POST_PATTERNS))
                )
                .exceptionHandling(exceptionHandling -> exceptionHandling
                        .authenticationEntryPoint(jsonAuthenticationEntryPoint)
                        .accessDeniedHandler(jsonAccessDeniedHandler)
                )
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .addFilterBefore(new SocialUserSessionFilter(users, errors), AuthorizationFilter.class);
        if (registrations.getIfAvailable() != null) {
            http.oauth2Login(oauth -> oauth
                    .authorizationEndpoint(endpoint -> endpoint.baseUri("/api/auth/oauth2/authorization")
                            .authorizationRequestResolver(new SocialAuthorizationRequestResolver(
                                    registrations.getObject(), notices, clock))
                            .authorizationRequestRepository(new SocialAuthorizationRequestRepository(clock)))
                    .redirectionEndpoint(endpoint -> endpoint.baseUri("/api/auth/oauth2/callback/*"))
                    .authorizedClientRepository(authorizedClients.getObject())
                    .successHandler(socialLoginSuccessHandler)
                    .failureHandler(socialLoginFailureHandler));
        }
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.admin.cors.allowed-origin}") String allowedOrigin
    ) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(List.of(allowedOrigin));
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        configuration.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN"));
        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }
}

package com.toadzip.backend.user.configuration;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * 소셜 로그인 설정. 로그인 뒤 돌아갈 주소는 항상 필요하고, 공급자 인증값은 소셜 로그인을 켰을 때
 * {@link SocialOAuthConfiguration}이 확인한다.
 */
@Validated
@ConfigurationProperties(prefix = "app.user.oauth")
public record SocialOAuthProperties(
        @DefaultValue Client google,
        @DefaultValue Client kakao,
        String redirectBaseUrl,
        @NotNull String successUrl,
        @NotNull String failureUrl
) {

    public record Client(String clientId, String clientSecret) {
    }
}

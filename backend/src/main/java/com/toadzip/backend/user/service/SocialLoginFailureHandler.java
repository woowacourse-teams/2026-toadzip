package com.toadzip.backend.user.service;

import com.toadzip.backend.user.configuration.SocialOAuthProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

@Component
public class SocialLoginFailureHandler implements AuthenticationFailureHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(SocialLoginFailureHandler.class);

    private final String failureUrl;

    public SocialLoginFailureHandler(SocialOAuthProperties properties) {
        this.failureUrl = properties.failureUrl();
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException {
        LOGGER.warn("event=user.login.failed phase=provider reason={}", exception.getClass().getSimpleName());
        response.sendRedirect(failureUrl);
    }

    public void failAfterProviderAuthentication(HttpServletResponse response) throws IOException {
        SecurityContextHolder.clearContext();
        response.sendRedirect(failureUrl);
    }
}

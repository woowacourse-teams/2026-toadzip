package com.toadzip.backend.interest.controller;

import com.toadzip.backend.global.security.LoginUser;
import com.toadzip.backend.interest.dto.NotificationInterestRequest;
import com.toadzip.backend.interest.dto.NotificationInterestResponse;
import com.toadzip.backend.interest.service.NotificationInterestService;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import com.toadzip.backend.privacy.controller.PrivacyCookieSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notification-interest-events")
@RequiredArgsConstructor
public class NotificationInterestController {

    private final NotificationInterestService service;
    private final PrivacyCookieSupport privacyCookie;

    @PostMapping
    public NotificationInterestResponse record(
            @Valid @RequestBody NotificationInterestRequest request, @LoginUser(required = false) Long userId,
            HttpServletRequest servletRequest) {
        return service.record(request, userId, privacyCookie.readToken(servletRequest));
    }
}

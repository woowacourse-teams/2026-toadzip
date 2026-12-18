package com.toadzip.backend.privacy.controller;

import com.toadzip.backend.global.security.LoginUser;
import com.toadzip.backend.privacy.dto.AnalyticsContextResponse;
import com.toadzip.backend.privacy.dto.PrivacyChoiceRequest;
import com.toadzip.backend.privacy.dto.PrivacyChoiceResponse;
import com.toadzip.backend.privacy.dto.PrivacyNoticeResponse;
import com.toadzip.backend.privacy.exception.PrivacyErrorCode;
import com.toadzip.backend.privacy.exception.PrivacyException;
import com.toadzip.backend.privacy.service.AnalyticsConsentService;
import com.toadzip.backend.privacy.service.PrivacyNoticeService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/privacy")
@RequiredArgsConstructor
public class PrivacyController {

    private final AnalyticsConsentService consents;
    private final PrivacyNoticeService notices;
    private final PrivacyCookieSupport cookies;

    @GetMapping("/notices/current")
    public ResponseEntity<Map<String, List<PrivacyNoticeResponse>>> notices() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache())
                .body(Map.of("documents", notices.currentDocuments()));
    }

    @GetMapping("/notices/{key}/{version}")
    public ResponseEntity<PrivacyNoticeResponse> notice(@PathVariable String key, @PathVariable String version) {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).body(notices.find(key, version));
    }

    @GetMapping("/analytics-context")
    public ResponseEntity<AnalyticsContextResponse> context(@LoginUser(required = false) Long userId, HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(consents.context(userId, cookies.readToken(request)));
    }

    @PostMapping("/analytics/guest-context")
    public ResponseEntity<AnalyticsContextResponse> prepareGuest(@LoginUser(required = false) Long userId,
            HttpServletRequest request) {
        requireGuest(userId);
        var prepared = consents.prepareGuest(cookies.readToken(request));
        AnalyticsContextResponse context = prepared.context();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookies.header(prepared.token(), context.checkedAt(),
                        context.consent().expiresAt())).body(context);
    }

    @PostMapping("/analytics/guest")
    public ResponseEntity<PrivacyChoiceResponse> chooseGuest(@LoginUser(required = false) Long userId, HttpServletRequest request,
            @RequestBody PrivacyChoiceRequest choice) {
        requireGuest(userId);
        String token = cookies.readToken(request);
        PrivacyChoiceResponse response = consents.chooseGuest(token, choice);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookies.header(token, response.current().checkedAt(),
                        response.current().consent().expiresAt())).body(response);
    }

    @PostMapping("/analytics/me")
    public ResponseEntity<PrivacyChoiceResponse> chooseMember(@LoginUser long userId,
            @RequestBody PrivacyChoiceRequest choice) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(consents.chooseMember(userId, choice));
    }

    private void requireGuest(Long userId) {
        if (userId != null) {
            throw new PrivacyException(PrivacyErrorCode.FORBIDDEN, "로그인 상태에서는 회원의 선택을 변경해 주세요.");
        }
    }
}

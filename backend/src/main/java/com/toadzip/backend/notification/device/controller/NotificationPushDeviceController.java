package com.toadzip.backend.notification.device.controller;

import com.toadzip.backend.global.security.LoginUser;
import com.toadzip.backend.notification.device.dto.NotificationDeviceBinding;
import com.toadzip.backend.notification.device.dto.NotificationPushDeviceRequest;
import com.toadzip.backend.notification.device.dto.NotificationPushDeviceResponse;
import com.toadzip.backend.notification.device.dto.NotificationPushDeviceSummaryResponse;
import com.toadzip.backend.notification.device.dto.NotificationPushDisableRequest;
import com.toadzip.backend.notification.device.service.NotificationPushDeviceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

@RestController
@RequestMapping("/api/v1/notification-push-devices")
public class NotificationPushDeviceController {
    private final NotificationPushDeviceService service;
    private final boolean secureCookie;

    public NotificationPushDeviceController(NotificationPushDeviceService service,
            @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie) {
        this.service = service;
        this.secureCookie = secureCookie;
    }

    @PostMapping
    public ResponseEntity<NotificationPushDeviceResponse> register(@LoginUser long userId,
            @CookieValue(name = "notification-device", required = false) UUID installation,
            @Valid @RequestBody NotificationPushDeviceRequest body, HttpServletRequest request) {
        UUID id = installation;
        if (id == null) {
            id = UUID.randomUUID();
        }
        var session = request.getSession();
        synchronized (WebUtils.getSessionMutex(session)) {
            session.getAttribute(NotificationDeviceBinding.SESSION_ATTRIBUTE);
            var result = service.register(userId, id, body);
            session.setAttribute(NotificationDeviceBinding.SESSION_ATTRIBUTE,
                    new NotificationDeviceBinding(id, userId, Long.parseLong(result.bindingVersion())));
            String cookie = ResponseCookie.from("notification-device", id.toString()).httpOnly(true)
                    .secure(secureCookie).sameSite("Lax").path("/").maxAge(Duration.ofDays(365)).build().toString();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.SET_COOKIE, cookie)
                    .body(result);
        }
    }

    @GetMapping("/current")
    public ResponseEntity<NotificationPushDeviceResponse> current(@LoginUser long userId,
            @CookieValue(name = "notification-device", required = false) UUID installation, HttpServletRequest request) {
        var session = request.getSession();
        synchronized (WebUtils.getSessionMutex(session)) {
            var existing = session.getAttribute(NotificationDeviceBinding.SESSION_ATTRIBUTE);
            var result = service.current(userId, installation);
            if (result.enabled() && existing == null) {
                session.setAttribute(NotificationDeviceBinding.SESSION_ATTRIBUTE,
                        new NotificationDeviceBinding(installation, userId, Long.parseLong(result.bindingVersion())));
            }
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
        }
    }

    @GetMapping
    public ResponseEntity<List<NotificationPushDeviceSummaryResponse>> devices(@LoginUser long userId,
            @CookieValue(name = "notification-device", required = false) UUID installation) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.devices(userId, installation));
    }

    @DeleteMapping("/{deviceId}")
    public ResponseEntity<Void> disableDevice(@LoginUser long userId, @PathVariable UUID deviceId,
            @Valid @RequestBody NotificationPushDisableRequest body) {
        service.disable(userId, deviceId, body);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @DeleteMapping("/current")
    public ResponseEntity<Void> disable(@LoginUser long userId,
            @CookieValue(name = "notification-device", required = false) UUID installation,
            @Valid @RequestBody NotificationPushDisableRequest body) {
        service.disable(userId, installation, body);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}

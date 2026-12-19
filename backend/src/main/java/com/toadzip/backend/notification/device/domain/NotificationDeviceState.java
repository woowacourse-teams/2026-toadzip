package com.toadzip.backend.notification.device.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public record NotificationDeviceState(UUID id, long userId, String fid, long bindingVersion, boolean enabled,
        Instant consentedAt, boolean resumeAfterLogin, String platform, String browser) {

    public static NotificationDeviceState firstRegistration(UUID id, long user, String fid, Instant consentedAt,
            String platform, String browser) {
        return new NotificationDeviceState(id, user, fid, 1, true, consentedAt, false, platform, browser);
    }

    /** 요청이 기대한 연결 버전이 지금 연결과 다르면 충돌이다. 처음 등록하는 기기는 버전을 기대하지 않아야 한다. */
    public static boolean conflictsWith(Optional<NotificationDeviceState> current, Long expectedVersion) {
        return current.map(device -> !Long.valueOf(device.bindingVersion).equals(expectedVersion))
                .orElse(expectedVersion != null);
    }

    /** 같은 사용자가 같은 fid로 켜 둔 연결이면 버전과 동의 시각을 이어 쓰고, 아니면 버전을 올린 새 연결이다. */
    public NotificationDeviceState reregister(long user, String registration, Instant consentedNow, String newPlatform,
            String newBrowser) {
        long nextVersion = Math.incrementExact(bindingVersion);
        if (retainsBinding(user, registration)) {
            return new NotificationDeviceState(id, user, registration, bindingVersion, true, consentedAt, false,
                    newPlatform, newBrowser);
        }
        return new NotificationDeviceState(id, user, registration, nextVersion, true, consentedNow, false,
                newPlatform, newBrowser);
    }

    public boolean retainsBinding(long user, String registration) {
        return enabled && userId == user && fid.equals(registration);
    }

    /** 이미 같은 사용자가 끈 연결이면 같은 버전이나 끄기 직전 버전의 끄기 요청을 성공으로 본다. */
    public boolean isDisabledBy(long user, long version) {
        return userId == user && !enabled && !resumeAfterLogin
                && (bindingVersion == version || bindingVersion - 1 == version);
    }

    public boolean isOwnedBy(long user) {
        return userId == user;
    }

    public boolean receivesFor(long user) {
        return enabled && isOwnedBy(user);
    }

    public boolean resumesAfterLoginFor(long user) {
        return resumeAfterLogin && isOwnedBy(user);
    }
}

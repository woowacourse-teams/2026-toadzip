package com.toadzip.backend.notification.device.service;

import com.toadzip.backend.notification.device.domain.NotificationDeviceState;
import com.toadzip.backend.notification.device.dto.NotificationDeviceBinding;
import com.toadzip.backend.notification.device.dto.NotificationPushDeviceRequest;
import com.toadzip.backend.notification.device.dto.NotificationPushDeviceResponse;
import com.toadzip.backend.notification.device.dto.NotificationPushDeviceSummaryResponse;
import com.toadzip.backend.notification.device.dto.NotificationPushDisableRequest;
import com.toadzip.backend.notification.device.exception.NotificationDeviceConflictException;
import com.toadzip.backend.notification.device.repository.NotificationPushDeviceRepository;
import com.toadzip.backend.notification.exception.InvalidNotificationRequestException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class NotificationPushDeviceService {
    private final NotificationPushDeviceRepository repository;
    private final Clock clock;

    @Transactional
    public NotificationPushDeviceResponse register(long userId, UUID installation, NotificationPushDeviceRequest request) {
        verifyUser(userId, request.expectedUserId());
        repository.lockRegistration(installation, request.fid());
        var existing = repository.find(installation);
        Long expected = parseVersion(request.expectedBindingVersion());
        if (NotificationDeviceState.conflictsWith(existing, expected)
                || repository.hasOtherInstallation(installation, request.fid())) {
            throw new NotificationDeviceConflictException();
        }
        Instant consentedAt = clock.instant();
        var device = existing
                .map(previous -> previous.reregister(userId, request.fid(), consentedAt, request.platform(),
                        request.browser()))
                .orElseGet(() -> NotificationDeviceState.firstRegistration(installation, userId, request.fid(),
                        consentedAt, request.platform(), request.browser()));
        repository.save(device, clock.instant());
        return response(device, userId);
    }

    @Transactional(readOnly = true)
    public NotificationPushDeviceResponse current(long userId, UUID installation) {
        return repository.find(installation).map(device -> response(device, userId))
                .orElseGet(() -> new NotificationPushDeviceResponse(null, false, null, false, false));
    }

    @Transactional(readOnly = true)
    public List<NotificationPushDeviceSummaryResponse> devices(long userId, UUID installation) {
        return repository.findReceivingDevices(userId).stream()
                .map(device -> new NotificationPushDeviceSummaryResponse(device.id().toString(),
                        Long.toString(device.bindingVersion()), device.platform(), device.browser(), device.lastSeenAt(),
                        device.enabled(), device.resumeAfterLogin(), device.id().equals(installation)))
                .toList();
    }

    @Transactional
    public void disable(long userId, UUID installation, NotificationPushDisableRequest request) {
        verifyUser(userId, request.expectedUserId());
        Long version = parseVersion(request.bindingVersion());
        if (version == null) {
            throw new InvalidNotificationRequestException();
        }
        if (installation == null) {
            throw new NotificationDeviceConflictException();
        }
        if (repository.disable(userId, installation, version)) {
            return;
        }
        if (repository.find(installation).filter(device -> device.isDisabledBy(userId, version)).isEmpty()) {
            throw new NotificationDeviceConflictException();
        }
    }

    @Transactional
    public void disableSessionBinding(long userId, NotificationDeviceBinding binding) {
        if (binding != null && binding.userId() == userId) {
            repository.pauseForLogout(userId, binding.deviceId(), binding.version(), clock.instant());
        }
    }

    private NotificationPushDeviceResponse response(NotificationDeviceState device, long userId) {
        return new NotificationPushDeviceResponse(device.id().toString(), device.receivesFor(userId),
                Long.toString(device.bindingVersion()), device.resumesAfterLoginFor(userId), device.isOwnedBy(userId));
    }

    private void verifyUser(long userId, String expected) {
        if (!Long.toString(userId).equals(expected)) {
            throw new NotificationDeviceConflictException();
        }
    }

    private Long parseVersion(String value) {
        if (value == null) {
            return null;
        }
        try {
            long version = Long.parseLong(value);
            if (version < 1) {
                throw new InvalidNotificationRequestException();
            }
            return version;
        } catch (NumberFormatException exception) {
            throw new InvalidNotificationRequestException();
        }
    }
}

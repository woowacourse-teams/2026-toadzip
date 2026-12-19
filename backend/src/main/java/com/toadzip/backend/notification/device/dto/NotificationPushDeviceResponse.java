package com.toadzip.backend.notification.device.dto;

public record NotificationPushDeviceResponse(String deviceId, boolean enabled, String bindingVersion,
        boolean resumeAfterLogin, boolean knownForUser) {
}

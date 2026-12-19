package com.toadzip.backend.notification.device.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record NotificationPushDeviceRequest(@NotBlank @Size(max = 512)
        @Pattern(regexp = "[^\\p{javaWhitespace}]*", message = "공백 문자를 포함할 수 없습니다.") String fid,
        @NotBlank @Pattern(regexp = "[1-9][0-9]{0,18}") String expectedUserId,
        @Pattern(regexp = "[1-9][0-9]{0,18}") String expectedBindingVersion,
        @Pattern(regexp = "IOS|IPADOS|ANDROID|MAC|WINDOWS|LINUX|OTHER") String platform,
        @Pattern(regexp = "CHROME|SAFARI|EDGE|FIREFOX|SAMSUNG|HOME_SCREEN|OTHER") String browser) {
}

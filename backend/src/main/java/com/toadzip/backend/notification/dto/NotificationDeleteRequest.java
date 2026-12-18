package com.toadzip.backend.notification.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record NotificationDeleteRequest(
        @Size(min = 1, max = 1000, message = "1개 이상 1000개 이하여야 합니다.")
        List<@NotNull(message = "필수 값입니다.")
        @Pattern(regexp = NotificationDeleteRequest.ID_PATTERN, message = "알림 ID 형식이 올바르지 않습니다.") String> ids,
        @Pattern(regexp = NotificationDeleteRequest.ID_PATTERN, message = "알림 ID 형식이 올바르지 않습니다.")
        String deleteThrough,
        @Size(max = 1000)
        List<@NotNull(message = "필수 값입니다.")
        @Pattern(regexp = NotificationDeleteRequest.ID_PATTERN, message = "알림 ID 형식이 올바르지 않습니다.") String> excludedIds) {

    private static final String ID_PATTERN = "[1-9][0-9]{0,18}";
}

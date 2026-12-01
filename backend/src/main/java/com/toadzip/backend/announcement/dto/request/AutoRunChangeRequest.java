package com.toadzip.backend.announcement.dto.request;

import jakarta.validation.constraints.NotNull;

public record AutoRunChangeRequest(@NotNull Boolean enabled) {
}

package com.toadzip.backend.correction.automation.dto;

import jakarta.validation.constraints.NotNull;

public record AutoRunChangeRequest(@NotNull Boolean enabled) {
}

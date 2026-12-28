package com.toadzip.backend.ingest.kapt.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** @param kaptCode 이 단지와 같은 K-apt 단지의 코드. 이을 곳이 없으면 비운다 */
public record KaptLinkRequest(@NotNull @PositiveOrZero Long version, @Size(min = 1, max = 20) String kaptCode) {
}

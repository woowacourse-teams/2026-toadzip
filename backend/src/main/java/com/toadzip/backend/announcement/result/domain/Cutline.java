package com.toadzip.backend.announcement.result.domain;

import jakarta.persistence.Embeddable;

/**
 * 뽑힌 사람 가운데 가장 낮은 순위와 그 순위의 가장 낮은 점수. 점수가 0인 것과 값이 없는 것(신청이 없거나 서류 대상자가 모두 부적격)은
 * 다르다.
 */
@Embeddable
public record Cutline(String rank, Integer score) {

    public Cutline {
        if (rank == null || rank.isBlank()) {
            throw new IllegalArgumentException("커트라인에는 순위가 있어야 합니다.");
        }
    }
}

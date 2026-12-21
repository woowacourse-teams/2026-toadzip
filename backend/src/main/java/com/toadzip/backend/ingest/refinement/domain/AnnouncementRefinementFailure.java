package com.toadzip.backend.ingest.refinement.domain;

import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.housing.domain.AgencyCode;
import com.toadzip.backend.ingest.failure.domain.IngestFailure;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * LH·SH·GH 공고 정제가 끝내지 못한 원천. 원천 키는 SH·GH는 공고 원천 식별자({@code SH:seq}, {@code GH:pbancNo})이고, LH는
 * 공고목록 원천 키({@code 연계시스템:상위유형:유형:공고ID})다. 정제할 원천을 읽지 못한 실패는 묶음 이름(예: {@code SH 페이지 123})을
 * 키로 쓴다.
 */
@Getter
@Entity
@Table(name = "announcement_refinement_failures")
@NoArgsConstructor(access = PROTECTED)
public class AnnouncementRefinementFailure extends IngestFailure<AnnouncementRefinementFailure> {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private AgencyCode provider;

    /**
     * 정제하지 못한 원천 공고의 원천 키({@code LH:공고ID}, {@code SH:seq}, {@code GH:pbancNo}). 그 원천을 따르는 공고를 찾는 키다. 원천을
     * 읽지 못한 실패는 비어 있다.
     */
    private String sourceAnnouncementKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private AnnouncementRefinementFailureReason reason;

    private AnnouncementRefinementFailure(AgencyCode provider, String sourceKey, String sourceAnnouncementKey,
            AnnouncementRefinementFailureReason reason, String detail, Instant occurredAt) {
        super(sourceKey, reason, detail, occurredAt);
        this.provider = provider;
        this.reason = reason;
        this.sourceAnnouncementKey = sourceAnnouncementKey;
    }

    /** sourceAnnouncementKey는 원천 하나를 정제하다 난 실패에만 있고, 묶음을 읽다 난 실패에는 null이다. */
    public static AnnouncementRefinementFailure observed(AgencyCode provider, String sourceKey,
            String sourceAnnouncementKey, AnnouncementRefinementFailureReason reason, String detail,
            Instant occurredAt) {
        if (provider == null) {
            throw new IllegalArgumentException("공급기관은 필수입니다.");
        }
        return new AnnouncementRefinementFailure(provider, sourceKey, sourceAnnouncementKey, reason, detail,
                occurredAt);
    }

    @Override
    protected void updateObservedDetails(AnnouncementRefinementFailure observed) {
        sourceAnnouncementKey = observed.sourceAnnouncementKey;
    }
}

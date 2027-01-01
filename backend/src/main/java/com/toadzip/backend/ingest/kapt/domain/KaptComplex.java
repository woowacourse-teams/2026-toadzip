package com.toadzip.backend.ingest.kapt.domain;

import static lombok.AccessLevel.PROTECTED;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** K-apt(공동주택관리정보시스템)에 등록된 단지. 두꺼비집 단지가 있는 법정동의 단지만 둔다. */
@Getter
@Entity
@Table(name = "kapt_complexes")
@NoArgsConstructor(access = PROTECTED)
public class KaptComplex {

    /** 세대수나 면적이 비어 있던 단지는 이만큼 지난 뒤 다시 묻는다. */
    private static final Duration INCOMPLETE_INFO_AGE = Duration.ofDays(30);
    /** K-apt가 세대수나 면적을 고칠 수 있어, 모두 받은 단지도 이만큼 지나면 다시 묻는다. */
    private static final Duration INFO_AGE = Duration.ofDays(90);
    /** 값을 읽지 못한 단지는 하루를 쉬어, 늘 실패하는 단지가 하루 호출 한도를 쓰지 않게 한다. 연결 장애·호출 제한은 세지 않는다. */
    private static final Duration REST_AFTER_FAILURE = Duration.ofDays(1);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 20)
    private String kaptCode;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, length = 10)
    private String legalDongCode;

    /** 마지막으로 단지 목록에서 본 시각. */
    @Column(nullable = false)
    private Instant listedAt;

    @Column(columnDefinition = "text")
    private String roadAddress;

    private Integer householdCount;

    @Column(precision = 14, scale = 4)
    private BigDecimal exclusiveAreaTotal;

    /** 기본정보를 받은 시각. 받기 전에는 비어 있다. */
    private Instant infoCollectedAt;

    /** 연결 장애·호출 제한이 아닌 이유로 마지막 요청이 실패한 시각. 그 뒤 성공했으면 비어 있다. */
    private Instant failedAt;

    public static KaptComplex listed(KaptListing listing, Instant now) {
        KaptComplex complex = new KaptComplex();
        complex.kaptCode = listing.kaptCode();
        complex.relist(listing, now);
        return complex;
    }

    public void relist(KaptListing listing, Instant now) {
        name = listing.name();
        legalDongCode = listing.legalDongCode();
        listedAt = now;
    }

    /** K-apt가 비워 보낸 값은 앞서 받은 값을 둔다. 함께 비우면 이어진 단지의 관리비가 사라진다. */
    public void describe(KaptBasicInfo info, Instant now) {
        if (roadAddress == null || !info.roadAddress().isBlank()) {
            roadAddress = info.roadAddress();
        }
        if (householdCount == null || info.householdCount() > 0) {
            householdCount = info.householdCount();
        }
        if (exclusiveAreaTotal == null || info.exclusiveAreaTotal().signum() > 0) {
            exclusiveAreaTotal = info.exclusiveAreaTotal();
        }
        infoCollectedAt = now;
        failedAt = null;
    }

    public void failed(Instant now) {
        failedAt = now;
    }

    public void recovered() {
        failedAt = null;
    }

    public boolean needsInfo(Instant now) {
        if (isResting(now)) {
            return false;
        }
        return infoCollectedAt == null || !now.isBefore(infoCollectedAt.plus(infoAge()));
    }

    private Duration infoAge() {
        if (isDescribed()) {
            return INFO_AGE;
        }
        return INCOMPLETE_INFO_AGE;
    }

    public boolean isResting(Instant now) {
        return failedAt != null && now.isBefore(failedAt.plus(REST_AFTER_FAILURE));
    }

    /** 관리비를 한 집의 값으로 나눌 세대수와 면적이 모두 있는지. */
    public boolean isDescribed() {
        return infoCollectedAt != null && householdCount > 0 && exclusiveAreaTotal.signum() > 0;
    }
}

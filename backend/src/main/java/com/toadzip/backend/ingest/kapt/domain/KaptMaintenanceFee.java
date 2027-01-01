package com.toadzip.backend.ingest.kapt.domain;

import static lombok.AccessLevel.PROTECTED;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** K-apt가 공개한 단지 한 곳의 한 달 관리비 원천. API로는 항목을 모두 받았을 때만 저장한다. */
@Getter
@Entity
@Table(name = "kapt_maintenance_fees", uniqueConstraints = @UniqueConstraint(
        name = "uk_kapt_maintenance_fees_month", columnNames = {"kapt_code", "fee_month"}))
@NoArgsConstructor(access = PROTECTED)
public class KaptMaintenanceFee {

    /** 아직 금액을 올리지 않은 단지는 이만큼 지난 뒤 다시 묻는다. */
    private static final Duration UNPUBLISHED_AGE = Duration.ofDays(7);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String kaptCode;

    /** 관리비가 발생한 달의 첫날. */
    @Column(nullable = false)
    private LocalDate feeMonth;

    /** 항목({@link KaptFeeItem})마다 받은 세부 금액의 JSON. 엑셀로 채운 달은 합계 하나뿐이라 항목별 금액으로 쓸 수 없다. */
    @Column(nullable = false, columnDefinition = "text")
    private String items;

    @Column(nullable = false)
    private boolean published;

    @Column(nullable = false)
    private Instant collectedAt;

    public static KaptMaintenanceFee of(String kaptCode, YearMonth month) {
        KaptMaintenanceFee fee = new KaptMaintenanceFee();
        fee.kaptCode = kaptCode;
        fee.feeMonth = month.atDay(1);
        return fee;
    }

    public void collected(String items, boolean published, Instant now) {
        this.items = items;
        this.published = published;
        collectedAt = now;
    }

    public boolean needsCollection(Instant now) {
        return !published && !now.isBefore(collectedAt.plus(UNPUBLISHED_AGE));
    }

    public YearMonth month() {
        return YearMonth.from(feeMonth);
    }
}

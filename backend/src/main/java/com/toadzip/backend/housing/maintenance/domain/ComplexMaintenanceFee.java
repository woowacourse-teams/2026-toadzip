package com.toadzip.backend.housing.maintenance.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.housing.domain.HousingComplex;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/** 단지에 보이는 가장 최근 달의 관리비. 공개 원천에서 언제든 다시 만들 수 있는 값이다. */
@Entity
@Table(name = "housing_complex_maintenance_fees")
@NoArgsConstructor(access = PROTECTED)
public class ComplexMaintenanceFee {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "housing_complex_id", nullable = false, unique = true)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private HousingComplex housingComplex;

    /** 기준 월의 첫날. */
    @Column(nullable = false)
    private LocalDate feeMonth;

    @Column(nullable = false)
    private long commonTotal;

    @Column(nullable = false)
    private long electricityTotal;

    @Column(nullable = false)
    private long waterTotal;

    @Column(nullable = false)
    private long heatingTotal;

    @Column(nullable = false)
    private long otherUsageTotal;

    @Column(nullable = false, precision = 14, scale = 4)
    private BigDecimal exclusiveAreaTotal;

    @Column(nullable = false)
    private int householdCount;

    @Column(nullable = false, length = 20)
    private String sourceKey;

    public static ComplexMaintenanceFee create(HousingComplex complex, MaintenanceFee fee) {
        ComplexMaintenanceFee stored = new ComplexMaintenanceFee();
        stored.housingComplex = complex;
        stored.change(fee);
        return stored;
    }

    public void change(MaintenanceFee fee) {
        feeMonth = fee.month().atDay(1);
        commonTotal = fee.commonTotal();
        electricityTotal = fee.usage().electricity();
        waterTotal = fee.usage().water();
        heatingTotal = fee.usage().heating();
        otherUsageTotal = fee.usage().other();
        exclusiveAreaTotal = fee.exclusiveAreaTotal();
        householdCount = fee.householdCount();
        sourceKey = fee.sourceKey();
    }

    public long housingComplexId() {
        return housingComplex.getId();
    }

    public MaintenanceFee toMaintenanceFee() {
        return new MaintenanceFee(YearMonth.from(feeMonth), commonTotal,
                new UsageFees(electricityTotal, waterTotal, heatingTotal, otherUsageTotal), exclusiveAreaTotal,
                householdCount, sourceKey);
    }
}

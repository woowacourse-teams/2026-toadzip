package com.toadzip.backend.announcement.home.domain;

import static jakarta.persistence.FetchType.LAZY;
import static lombok.AccessLevel.PROTECTED;

import com.toadzip.backend.announcement.supply.domain.SupplyRowTarget;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Embedded;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.math.BigDecimal;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 집 하나를 공급대상 하나(모집단위의 칸)가 빌릴 때의 금액. 같은 집도 1순위와 2순위의 금액이 다르다. */
@Getter
@Embeddable
@NoArgsConstructor(access = PROTECTED)
public class HomeLease {

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "supply_row_target_id", nullable = false)
    private SupplyRowTarget cell;

    @Embedded
    private Amounts amounts;

    private HomeLease(SupplyRowTarget cell, Amounts amounts) {
        this.cell = cell;
        this.amounts = amounts;
    }

    public static HomeLease create(SupplyRowTarget cell, Amounts amounts) {
        if (cell == null) {
            throw new IllegalArgumentException("집의 금액은 공급대상에 속해야 한다.");
        }
        if (amounts == null || amounts.empty()) {
            throw new IllegalArgumentException("금액이 하나도 없는 집의 임대조건은 만들지 않는다.");
        }
        return new HomeLease(cell, amounts);
    }

    /**
     * 원 단위 금액. 모르는 값은 null이고 0과 구분한다. 기본 보증금·월임대료와 보증금을 최대로 올렸을 때의 보증금·월임대료, 보증금 없이
     * 낼 때의 월임대료다.
     */
    @Embeddable
    public record Amounts(
            @Column(name = "rental_deposit", precision = 19) BigDecimal rentalDeposit,
            @Column(name = "monthly_rent", precision = 19) BigDecimal monthlyRent,
            @Column(name = "max_converted_deposit", precision = 19) BigDecimal maxConvertedDeposit,
            @Column(name = "min_converted_monthly_rent", precision = 19) BigDecimal minConvertedMonthlyRent,
            @Column(name = "no_deposit_monthly_rent", precision = 19) BigDecimal noDepositMonthlyRent) {

        public Amounts {
            if (Stream.of(rentalDeposit, monthlyRent, maxConvertedDeposit, minConvertedMonthlyRent, noDepositMonthlyRent)
                    .anyMatch(amount -> amount != null && amount.signum() < 0)) {
                throw new IllegalArgumentException("집의 금액은 음수일 수 없다.");
            }
        }

        public boolean empty() {
            return Stream.of(rentalDeposit, monthlyRent, maxConvertedDeposit, minConvertedMonthlyRent, noDepositMonthlyRent)
                    .allMatch(amount -> amount == null);
        }
    }
}

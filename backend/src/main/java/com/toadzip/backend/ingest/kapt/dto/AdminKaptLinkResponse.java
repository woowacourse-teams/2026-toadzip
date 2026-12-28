package com.toadzip.backend.ingest.kapt.dto;

import com.toadzip.backend.housing.domain.HousingComplex;
import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import com.toadzip.backend.ingest.kapt.domain.KaptComplex;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * 관리자가 단지와 K-apt 단지를 견주어 잇는 화면의 값.
 *
 * @param roadAddress 두꺼비집에 등록된 이 단지의 주소
 * @param householdCount 두꺼비집에 등록된 이 단지의 세대수. 모르면 null
 * @param decidedByAdmin 관리자가 정했으면 true, 주소와 세대수로 자동으로 이으면 false
 * @param linkedKaptCode 지금 이어진 K-apt 단지. 없으면 null
 * @param fee 지금 보이는 관리비. 없으면 null
 * @param candidates 이을 수 있는 K-apt 단지. 이 단지와 법정동이 같은 곳과 지금 이어진 곳이다
 */
public record AdminKaptLinkResponse(
        long complexId, long version, String roadAddress, Integer householdCount, boolean decidedByAdmin,
        String linkedKaptCode, FeeResponse fee, List<CandidateResponse> candidates
) {

    public static AdminKaptLinkResponse of(HousingComplex complex, boolean decidedByAdmin, String linkedKaptCode,
            Optional<MaintenanceFee> fee, List<KaptComplex> candidates) {
        return new AdminKaptLinkResponse(complex.getId(), complex.getVersion(), complex.getAddress().getRoadAddress(),
                complex.getTotalHouseholdCount(), decidedByAdmin, linkedKaptCode,
                fee.map(FeeResponse::of).orElse(null), candidates.stream().map(CandidateResponse::of).toList());
    }

    /** @param commonFeePerArea 전용면적 1㎡의 한 달 공용관리비(원) */
    public record FeeResponse(YearMonth month, long commonFeePerArea) {

        private static FeeResponse of(MaintenanceFee fee) {
            return new FeeResponse(fee.month(), fee.commonFeePerArea());
        }
    }

    public record CandidateResponse(String kaptCode, String name, String roadAddress, int householdCount) {

        private static CandidateResponse of(KaptComplex complex) {
            return new CandidateResponse(complex.getKaptCode(), complex.getName(), complex.getRoadAddress(),
                    complex.getHouseholdCount());
        }
    }
}

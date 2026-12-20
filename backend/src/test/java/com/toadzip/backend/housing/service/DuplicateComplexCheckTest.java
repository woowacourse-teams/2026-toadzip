package com.toadzip.backend.housing.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.datachange.exception.DataChangeErrorCode;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class DuplicateComplexCheckTest {
    private final DuplicateComplexCheck check = new DuplicateComplexCheck(mock(HousingComplexRepository.class));

    @Test
    void 단지_유니크_인덱스_위반은_저장_전_확인과_같은_거절_사유로_바꾸고_다른_제약_위반은_바꾸지_않는다() {
        assertThat(check.translate(violation("uk_housing_complexes_place_supply_name"))).hasValueSatisfying(rejection -> {
            assertThat(rejection).isInstanceOf(AdminDataConflictException.class)
                    .hasMessage("같은 주소·공급유형에 같은 이름의 단지가 이미 있습니다.");
            assertThat(rejection.errorCode()).isEqualTo(DataChangeErrorCode.ADMIN_DATA_CONFLICT);
        });
        assertThat(check.translate(violation("uk_housing_complexes_source_identifier"))).isEmpty();
    }

    private static DataIntegrityViolationException violation(String constraint) {
        return new DataIntegrityViolationException("could not execute statement", new IllegalStateException(
                "ERROR: duplicate key value violates unique constraint \"" + constraint + "\""));
    }
}

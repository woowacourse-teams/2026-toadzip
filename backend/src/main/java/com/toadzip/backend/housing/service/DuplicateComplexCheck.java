package com.toadzip.backend.housing.service;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import com.toadzip.backend.housing.domain.RentalType;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 휴지통 밖 단지는 도로명주소·공급유형·단지명이 같을 수 없다(공백은 빼고 비교한다). 같은 주소·공급유형이라도 이름이 다른 단지(주거복지동
 * 등)는 따로 둔다. 단지를 만들거나 이름·주소·공급유형을 바꾸거나 휴지통에서 복구하기 전에 확인해 거절 사유를 알린다. 값을 바꾼 뒤에
 * 조회하면 조회 전 자동 flush가 먼저 유니크 인덱스에 걸리므로 바꾸기 전에 부른다. 동시에 들어와 이 확인을 함께 통과한 요청은 유니크 인덱스
 * uk_housing_complexes_place_supply_name이 막고, GlobalExceptionAdvice가 같은 거절 사유로 답한다.
 */
@Component
@RequiredArgsConstructor
public class DuplicateComplexCheck {
    private final HousingComplexRepository complexes;

    /**
     * 이 값의 단지를 만들거나, 단지를 이 값으로 바꾸거나 복구할 수 있는지 확인한다. ownId는 바꾸는 단지의 ID이고 새 단지면 null이다.
     * 자기 자신은 겹치는 단지로 세지 않는다.
     */
    public void requireNoOther(Long ownId, String name, RentalType supplyType, String roadAddress) {
        if (existsOther(ownId, name, supplyType, roadAddress)) {
            throw duplicate();
        }
    }

    public boolean existsOther(Long ownId, String name, RentalType supplyType, String roadAddress) {
        return complexes.findActiveIdsBySamePlaceAndName(roadAddress, supplyType, name).stream()
                .anyMatch(id -> !id.equals(ownId));
    }

    /** 같은 단지인지 가르는 값. 저장하기 전인 단지끼리 겹치는지 볼 때 쓰며, 저장소 조회와 유니크 인덱스의 기준과 같다. */
    public static String key(String name, RentalType supplyType, String roadAddress) {
        return String.join("|", roadAddress.replace(" ", ""), supplyType.name(), name.replace(" ", ""));
    }

    private static AdminDataConflictException duplicate() {
        return new AdminDataConflictException("같은 주소·공급유형에 같은 이름의 단지가 이미 있습니다.");
    }
}

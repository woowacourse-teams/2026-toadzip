package com.toadzip.backend.housing.maintenance.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.housing.maintenance.domain.ComplexMaintenanceFee;
import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import com.toadzip.backend.housing.maintenance.repository.ComplexMaintenanceFeeRepository;
import com.toadzip.backend.housing.repository.HousingComplexRepository;
import com.toadzip.backend.writeownership.service.WriteOwnershipGuard;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 공개 원천에서 모은 관리비 전체로 단지 관리비를 다시 만든다. 달라진 단지만 쓰고, 이어진 원천이 없어진 단지는 비운다. */
@Service
@RequiredArgsConstructor
public class MaintenanceFeeReplacer {

    private final ComplexMaintenanceFeeRepository fees;
    private final HousingComplexRepository complexes;
    private final WriteOwnershipGuard ownership;

    /** @return 이번에 관리비가 바뀐 단지 수 */
    @Transactional
    public int replaceAll(Map<Long, MaintenanceFee> collected) {
        ownership.verifyWrite();
        Map<Long, ComplexMaintenanceFee> stored = fees.findAll().stream()
                .collect(toMap(ComplexMaintenanceFee::housingComplexId, Function.identity()));
        List<ComplexMaintenanceFee> gone = stored.values().stream()
                .filter(fee -> !collected.containsKey(fee.housingComplexId())).toList();
        fees.deleteAll(gone);
        int changed = gone.size();
        for (Map.Entry<Long, MaintenanceFee> entry : collected.entrySet()) {
            if (replace(stored.get(entry.getKey()), entry.getKey(), entry.getValue())) {
                changed++;
            }
        }
        return changed;
    }

    /** 단지 하나의 관리비만 바꾼다. */
    @Transactional
    public void replace(long complexId, MaintenanceFee fee) {
        ownership.verifyWrite();
        replace(fees.findByHousingComplexId(complexId).orElse(null), complexId, fee);
    }

    /** 단지 하나의 관리비를 비운다. */
    @Transactional
    public void clear(long complexId) {
        ownership.verifyWrite();
        fees.findByHousingComplexId(complexId).ifPresent(fees::delete);
    }

    private boolean replace(ComplexMaintenanceFee stored, long complexId, MaintenanceFee fee) {
        if (stored == null) {
            fees.save(ComplexMaintenanceFee.create(complexes.getReferenceById(complexId), fee));
            return true;
        }
        if (stored.toMaintenanceFee().equals(fee)) {
            return false;
        }
        stored.change(fee);
        return true;
    }
}

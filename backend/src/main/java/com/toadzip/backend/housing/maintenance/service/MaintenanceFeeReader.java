package com.toadzip.backend.housing.maintenance.service;

import static java.util.stream.Collectors.toMap;

import com.toadzip.backend.housing.maintenance.domain.ComplexMaintenanceFee;
import com.toadzip.backend.housing.maintenance.domain.MaintenanceFee;
import com.toadzip.backend.housing.maintenance.repository.ComplexMaintenanceFeeRepository;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 단지에 보일 관리비를 읽는다. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MaintenanceFeeReader {

    private final ComplexMaintenanceFeeRepository fees;

    public Optional<MaintenanceFee> find(long complexId) {
        return Optional.ofNullable(findAll(List.of(complexId)).get(complexId));
    }

    /** 관리비가 있는 단지만 담는다. */
    public Map<Long, MaintenanceFee> findAll(Collection<Long> complexIds) {
        if (complexIds.isEmpty()) {
            return Map.of();
        }
        return fees.findAllByHousingComplexIdIn(complexIds).stream()
                .collect(toMap(ComplexMaintenanceFee::housingComplexId, ComplexMaintenanceFee::toMaintenanceFee));
    }
}

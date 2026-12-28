package com.toadzip.backend.housing.maintenance.repository;

import com.toadzip.backend.housing.maintenance.domain.ComplexMaintenanceFee;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ComplexMaintenanceFeeRepository extends JpaRepository<ComplexMaintenanceFee, Long> {

    List<ComplexMaintenanceFee> findAllByHousingComplexIdIn(Collection<Long> housingComplexIds);
}

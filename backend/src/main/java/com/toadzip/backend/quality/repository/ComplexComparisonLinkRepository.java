package com.toadzip.backend.quality.repository;

import com.toadzip.backend.quality.domain.ComplexComparisonLink;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ComplexComparisonLinkRepository extends JpaRepository<ComplexComparisonLink, Long> {
    List<ComplexComparisonLink> findAllByHousingComplexIdOrderById(long housingComplexId);
}

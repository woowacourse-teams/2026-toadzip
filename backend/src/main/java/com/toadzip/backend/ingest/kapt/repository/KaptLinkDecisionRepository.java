package com.toadzip.backend.ingest.kapt.repository;

import com.toadzip.backend.ingest.kapt.domain.KaptLinkDecision;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KaptLinkDecisionRepository extends JpaRepository<KaptLinkDecision, Long> {

    Optional<KaptLinkDecision> findByHousingComplexId(long housingComplexId);
}

package com.toadzip.backend.ingest.lh.floorplan.repository;

import com.toadzip.backend.ingest.lh.floorplan.domain.LhAnnouncementPage;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LhAnnouncementPageRepository extends JpaRepository<LhAnnouncementPage, Long> {

    Optional<LhAnnouncementPage> findByPanId(String panId);
}

package com.toadzip.backend.announcement.registration.repository;

import com.toadzip.backend.announcement.registration.domain.AdminAnnouncementImport;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminAnnouncementImportRepository extends JpaRepository<AdminAnnouncementImport, Long> {

    boolean existsByJsonHash(String jsonHash);

    boolean existsBySourceDocumentId(String sourceDocumentId);
}

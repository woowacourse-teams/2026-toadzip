package com.toadzip.backend.ingest.myhome.mapping.repository;

import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeAnnouncementMappingFailure;
import com.toadzip.backend.ingest.failure.repository.IngestFailureRepository;
import java.util.List;

public interface MyHomeAnnouncementMappingFailureRepository
        extends IngestFailureRepository<MyHomeAnnouncementMappingFailure> {

    List<MyHomeAnnouncementMappingFailure> findAllBySourceAnnouncementIdentifier(String identifier);
}

package com.toadzip.backend.ingest.myhome.mapping.repository;

import com.toadzip.backend.ingest.failure.repository.IngestFailureStore;
import com.toadzip.backend.ingest.myhome.mapping.domain.MyHomeComplexMappingFailure;
import java.time.Clock;
import org.springframework.stereotype.Repository;

@Repository
public class MyHomeComplexMappingFailureStore extends IngestFailureStore<MyHomeComplexMappingFailure> {

    public MyHomeComplexMappingFailureStore(MyHomeComplexMappingFailureRepository repository, Clock clock) {
        super(repository, clock);
    }
}

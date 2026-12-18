package com.toadzip.backend.ingest.myhome.mapping.service;

import com.toadzip.backend.ingest.myhome.mapping.dto.MyHomeComplexMappingFailureResponse;
import com.toadzip.backend.ingest.myhome.mapping.repository.MyHomeComplexMappingFailureStore;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MyHomeComplexMappingService {

    private final MyHomeComplexMappingFailureStore failureStore;

    @Transactional(readOnly = true)
    public List<MyHomeComplexMappingFailureResponse> findFailures(int page, int size) {
        return failureStore.pending(page, size)
                .stream()
                .map(MyHomeComplexMappingFailureResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MyHomeComplexMappingFailureResponse> findFailureHistory(int page, int size) {
        return failureStore.history(page, size)
                .stream()
                .map(MyHomeComplexMappingFailureResponse::from)
                .toList();
    }
}

package com.toadzip.backend.ingest.myhome.mapping.controller;

import com.toadzip.backend.ingest.exception.RetiredIngestOperationException;
import com.toadzip.backend.ingest.myhome.mapping.dto.MyHomeComplexMappingFailureResponse;
import com.toadzip.backend.ingest.myhome.mapping.service.MyHomeComplexMappingService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/ingest/myhome/complex-mappings")
public class MyHomeComplexMappingController {

    private final MyHomeComplexMappingService mappingService;

    public MyHomeComplexMappingController(MyHomeComplexMappingService mappingService) {
        this.mappingService = mappingService;
    }

    @PostMapping
    public ResponseEntity<Void> mapAll() {
        throw RetiredIngestOperationException.complexRefinement();
    }

    @GetMapping("/failures/page")
    public ResponseEntity<List<MyHomeComplexMappingFailureResponse>> findFailurePage(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "100") @Min(1) @Max(200) int size
    ) {
        return ResponseEntity.ok(mappingService.findFailures(page, size));
    }

    @GetMapping("/failures/history")
    public ResponseEntity<List<MyHomeComplexMappingFailureResponse>> findFailureHistory(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "100") @Min(1) @Max(200) int size
    ) {
        return ResponseEntity.ok(mappingService.findFailureHistory(page, size));
    }
}

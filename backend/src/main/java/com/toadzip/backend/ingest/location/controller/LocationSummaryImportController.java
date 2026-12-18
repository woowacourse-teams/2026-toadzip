package com.toadzip.backend.ingest.location.controller;

import com.toadzip.backend.ingest.exception.RetiredIngestOperationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 지원을 종료한 위치정보요약DB 적재. 관리자 화면이 아직 부르므로 경로를 남겨 종료 안내로 응답한다. */
@RestController
@RequestMapping("/api/admin/ingest/juso/location-summaries")
public class LocationSummaryImportController {

    @PostMapping
    public ResponseEntity<Void> importMatches() {
        throw RetiredIngestOperationException.myHomeComplex();
    }
}

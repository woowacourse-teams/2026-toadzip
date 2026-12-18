package com.toadzip.backend.ingest.myhome.mapping.controller;

import com.toadzip.backend.ingest.exception.RetiredIngestOperationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 지원을 종료한 신규 단지 등록. 관리자 화면이 아직 부르므로 경로를 남겨 종료 안내로 응답한다. */
@RestController
@RequestMapping("/api/admin/ingest/myhome/initial-registration")
public class MyHomeInitialRegistrationController {

    @RequestMapping({"", "/**"})
    public ResponseEntity<Void> retired() {
        throw RetiredIngestOperationException.myHomeComplex();
    }
}

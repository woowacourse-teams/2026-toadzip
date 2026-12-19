package com.toadzip.backend.ingest.lh.revision.controller;

import com.toadzip.backend.ingest.lh.revision.dto.VerifiedLhRevisionRequest;
import com.toadzip.backend.ingest.lh.revision.service.VerifiedLhRevisionService;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/announcements/{announcementId}/revision")
public class AnnouncementRevisionController {

    private final VerifiedLhRevisionService revisionService;

    public AnnouncementRevisionController(VerifiedLhRevisionService revisionService) {
        this.revisionService = revisionService;
    }

    @Operation(summary = "확인한 LH 정정 공고 연결", description = "기존 두 공고의 PAN과 공식 근거로 개정 관계를 연결합니다.")
    @PutMapping
    @WriteLocked
    public ResponseEntity<Void> linkRevision(@PathVariable long announcementId,
            @Valid @RequestBody VerifiedLhRevisionRequest request) {
        revisionService.link(announcementId, request);
        return ResponseEntity.noContent().build();
    }
}

package com.toadzip.backend.ingest.lh.collection.controller;

import com.toadzip.backend.ingest.collection.domain.ExternalDataSource;
import com.toadzip.backend.ingest.collection.dto.ExternalDataCollectionReport;
import com.toadzip.backend.ingest.lh.collection.announcementcatalog.service.LhAnnouncementCatalogCollectionService;
import com.toadzip.backend.ingest.lh.collection.service.LhAnnouncementExternalCollectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/ingest/lh/announcements")
@RequiredArgsConstructor
public class LhAnnouncementCollectionController {

    private final LhAnnouncementCatalogCollectionService catalogCollectionService;

    private final LhAnnouncementExternalCollectionService collectionService;

    @PostMapping("/catalog")
    public ResponseEntity<ExternalDataCollectionReport> collectCatalog() {
        return responseOf(catalogCollectionService.collect());
    }

    @PostMapping("/details")
    public ResponseEntity<ExternalDataCollectionReport> collectDetails() {
        return responseOf(collectionService.collect(ExternalDataSource.LH_ANNOUNCEMENT_DETAIL));
    }

    private ResponseEntity<ExternalDataCollectionReport> responseOf(ExternalDataCollectionReport report) {
        if (report.failedRequestCount() > 0) {
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(report);
        }
        return ResponseEntity.ok(report);
    }
}

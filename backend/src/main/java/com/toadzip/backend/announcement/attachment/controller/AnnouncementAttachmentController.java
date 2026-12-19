package com.toadzip.backend.announcement.attachment.controller;

import com.toadzip.backend.announcement.attachment.dto.AttachmentContent;
import com.toadzip.backend.announcement.attachment.service.AnnouncementAttachmentService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AnnouncementAttachmentController {
    private final AnnouncementAttachmentService service;

    public AnnouncementAttachmentController(AnnouncementAttachmentService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/announcements/{announcementId}/attachments/{attachmentId}/content")
    public void read(
            @PathVariable long announcementId,
            @PathVariable long attachmentId,
            @RequestParam(defaultValue = "false") boolean download,
            HttpServletResponse response
    ) throws IOException {
        write(service.read(announcementId, attachmentId, download), download, response);
    }

    /** PDF 보정 화면이 공개 전인 미확정 공고의 첨부 PDF도 미리 보게 한다. */
    @GetMapping("/api/admin/announcements/{announcementId}/attachments/{attachmentId}/content")
    public void readForAdmin(
            @PathVariable long announcementId,
            @PathVariable long attachmentId,
            HttpServletResponse response
    ) throws IOException {
        write(service.readForAdmin(announcementId, attachmentId), false, response);
    }

    private void write(AttachmentContent content, boolean download, HttpServletResponse response) throws IOException {
        try (var file = content.file()) {
            ContentDisposition.Builder disposition = ContentDisposition.inline();
            MediaType type = MediaType.APPLICATION_PDF;
            if (download) {
                disposition = ContentDisposition.attachment();
                type = MediaType.APPLICATION_OCTET_STREAM;
            }
            String name = content.fileName().replaceAll("[\\p{Cntrl}/\\\\]", "_");
            response.setContentType(type.toString());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    disposition.filename(name, StandardCharsets.UTF_8).build().toString());
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setContentLengthLong(file.size());
            file.transferTo(response.getOutputStream());
        }
    }
}

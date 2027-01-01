package com.toadzip.backend.announcement.home.controller;

import com.toadzip.backend.announcement.home.domain.HomeListFile;
import com.toadzip.backend.announcement.home.dto.HomeListPreview;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesRequest;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesSummary;
import com.toadzip.backend.announcement.home.service.HomeListPreviewService;
import com.toadzip.backend.announcement.home.service.RecruitedHomeService;
import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 공고의 주택목록(집마다 면적과 금액이 다른 공고의 집). 엑셀을 읽어 보여 준 뒤, 관리자가 건물을 정한 목록을 저장한다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/announcements/{id}/homes")
public class RecruitedHomeController {

    private final HomeListPreviewService previews;
    private final RecruitedHomeService service;

    @GetMapping
    public ApiResponse<RecruitedHomesSummary> summary(@PathVariable long id) {
        return new ApiResponse<>(service.summary(id));
    }

    /** 수집이 받아 둔 첨부 엑셀을 읽는다. */
    @GetMapping("/attachments/{attachmentId}/preview")
    public ApiResponse<HomeListPreview> collected(@PathVariable long id, @PathVariable long attachmentId) {
        return new ApiResponse<>(previews.collected(id, attachmentId));
    }

    @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<HomeListPreview> preview(@PathVariable long id, @RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw new AdminDataInvalidException("주택목록 엑셀 파일을 선택해 주세요.");
        }
        if (file.getSize() > HomeListFile.MAX_BYTES) {
            throw new AdminDataInvalidException("주택목록 엑셀은 10MB 이하만 올릴 수 있습니다.");
        }
        return new ApiResponse<>(previews.uploaded(id, contentOf(file)));
    }

    @PutMapping
    @WriteLocked
    public ApiResponse<RecruitedHomesSummary> replace(@PathVariable long id,
            @Valid @RequestBody RecruitedHomesRequest request, Principal principal) {
        return new ApiResponse<>(service.replace(id, request, principal.getName()));
    }

    @DeleteMapping
    @WriteLocked
    public ApiResponse<RecruitedHomesSummary> clear(@PathVariable long id, @RequestParam @Min(0) long version,
            Principal principal) {
        return new ApiResponse<>(service.clear(id, version, principal.getName()));
    }

    private static byte[] contentOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw new AdminDataInvalidException("올린 엑셀 파일을 읽지 못했습니다.");
        }
    }
}

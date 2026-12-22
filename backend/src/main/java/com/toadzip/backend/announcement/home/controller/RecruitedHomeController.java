package com.toadzip.backend.announcement.home.controller;

import com.toadzip.backend.announcement.home.dto.HomeList;
import com.toadzip.backend.announcement.home.dto.HomeListPreview;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesRequest;
import com.toadzip.backend.announcement.home.dto.RecruitedHomesSummary;
import com.toadzip.backend.announcement.home.service.HomeListReader;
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

    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    private final HomeListReader reader;
    private final RecruitedHomeService service;

    @GetMapping
    public ApiResponse<RecruitedHomesSummary> summary(@PathVariable long id) {
        return new ApiResponse<>(service.summary(id));
    }

    @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<HomeListPreview> preview(@PathVariable long id, @RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            throw new AdminDataInvalidException("주택목록 엑셀 파일을 선택해 주세요.");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            throw new AdminDataInvalidException("주택목록 엑셀은 10MB 이하만 올릴 수 있습니다.");
        }
        // 파일을 읽는 동안 DB 연결을 쥐지 않게 트랜잭션을 열기 전에 읽는다.
        HomeList list = reader.read(contentOf(file));
        return new ApiResponse<>(service.preview(id, list));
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

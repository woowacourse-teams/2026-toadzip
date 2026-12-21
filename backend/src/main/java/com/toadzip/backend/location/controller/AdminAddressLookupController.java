package com.toadzip.backend.location.controller;

import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.location.dto.AddressCandidate;
import com.toadzip.backend.location.exception.AddressLookupException;
import com.toadzip.backend.location.service.AddressLookupService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@RequestMapping("/api/admin/addresses")
public class AdminAddressLookupController {

    private final AddressLookupService service;

    @GetMapping
    public ApiResponse<List<AddressCandidate>> lookup(@RequestParam String keyword,
            @RequestParam(required = false) String sourcePnu) {
        if (keyword.isBlank() || keyword.length() > 200) {
            throw new AddressLookupException("검색어는 1~200자로 입력해 주세요.", false);
        }
        return new ApiResponse<>(service.lookup(keyword, sourcePnu));
    }
}

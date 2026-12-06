package com.toadzip.backend.quality.controller;

import com.toadzip.backend.datachange.controller.AdminManagementApi;
import com.toadzip.backend.quality.dto.SupplyReview;
import com.toadzip.backend.quality.service.SupplyReviewService;
import com.toadzip.backend.global.response.ApiResponse;
import com.toadzip.backend.writeownership.service.WriteOwnershipService;
import jakarta.validation.Valid;
import java.security.Principal;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@AdminManagementApi
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/announcements/{id}/supply-corrections/reviews")
public class SupplyReviewController {
    private final SupplyReviewService reviews;
    private final WriteOwnershipService ownership;

    @GetMapping
    public ApiResponse<SupplyReview.Overview> reviews(@PathVariable long id) {
        return new ApiResponse<>(reviews.overview(id));
    }

    @PostMapping
    public ApiResponse<SupplyReview.Overview> review(@PathVariable long id,
            @Valid @RequestBody SupplyReview.Request request, Principal principal) {
        try (var lease = ownership.acquire()) {
            return new ApiResponse<>(reviews.record(id, request, principal.getName()));
        }
    }
}

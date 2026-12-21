package com.toadzip.backend.announcement.schedule.controller;

import com.toadzip.backend.announcement.schedule.dto.VerifiedApplicationSchedulesRequest;
import com.toadzip.backend.announcement.schedule.service.VerifiedApplicationScheduleService;
import com.toadzip.backend.writeownership.controller.WriteLocked;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/announcements/{announcementId}/application-schedules")
public class AnnouncementApplicationScheduleController {

    private final VerifiedApplicationScheduleService scheduleService;

    public AnnouncementApplicationScheduleController(VerifiedApplicationScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @Operation(summary = "확인한 접수 일정 전체 교체", description = "공고문 근거를 보존합니다. 검색 상태는 서울 날짜 기준입니다.")
    @PutMapping
    @WriteLocked
    public ResponseEntity<Void> replaceSchedules(@PathVariable long announcementId,
            @Valid @RequestBody VerifiedApplicationSchedulesRequest request,
            @RequestParam(required = false)
            @Min(0) Long version, Principal principal) {
        scheduleService.replace(announcementId, request, version, principal.getName());
        return ResponseEntity.noContent().build();
    }
}

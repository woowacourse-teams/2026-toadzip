package com.toadzip.backend.announcement.schedule.controller;

import com.toadzip.backend.announcement.schedule.service.AnnouncementCalendarService;
import com.toadzip.backend.announcement.schedule.service.CalendarFile;
import java.nio.charset.StandardCharsets;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AnnouncementCalendarController {

    private static final MediaType CALENDAR = new MediaType("text", "calendar", StandardCharsets.UTF_8);

    private final AnnouncementCalendarService service;

    /** 휴대폰에서 내려받기 대신 캘린더 앱의 추가 화면이 바로 뜨도록 첨부가 아닌 문서로 준다. */
    @GetMapping("/api/v1/announcements/{announcementId}/calendar.ics")
    public ResponseEntity<byte[]> calendar(@PathVariable long announcementId) {
        CalendarFile file = service.calendar(announcementId);
        return ResponseEntity.ok()
                .contentType(CALENDAR)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(file.fileName()).build().toString())
                .body(file.content().getBytes(StandardCharsets.UTF_8));
    }
}

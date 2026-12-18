package com.toadzip.backend.notification.controller;

import com.toadzip.backend.global.security.LoginUser;
import com.toadzip.backend.notification.dto.NotificationPageResponse;
import com.toadzip.backend.notification.dto.NotificationDeleteRequest;
import com.toadzip.backend.notification.service.NotificationDeleteService;
import com.toadzip.backend.notification.dto.NotificationReadAllRequest;
import com.toadzip.backend.notification.dto.NotificationUnreadCountResponse;
import com.toadzip.backend.notification.service.NotificationQueryService;
import com.toadzip.backend.notification.service.NotificationReadService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {
    private final NotificationQueryService queries;
    private final NotificationReadService reads;
    private final NotificationDeleteService deletes;

    @GetMapping
    public ResponseEntity<NotificationPageResponse> list(@LoginUser long userId,
            @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "20")
            @Min(value = 1, message = "1 이상이어야 합니다.")
            @Max(value = 50, message = "50 이하여야 합니다.") int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(queries.findForUser(userId, cursor, size));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<NotificationUnreadCountResponse> count(@LoginUser long userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(queries.countUnread(userId));
    }

    @PostMapping("/{id}/read")
    public ResponseEntity<Void> read(@LoginUser long userId, @PathVariable long id) {
        reads.markRead(userId, id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/read-all")
    public ResponseEntity<Void> readAll(@LoginUser long userId, @Valid @RequestBody NotificationReadAllRequest request) {
        reads.markAllRead(userId, request.readThrough());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
    @PostMapping("/delete")
    public ResponseEntity<Void> delete(@LoginUser long userId, @Valid @RequestBody NotificationDeleteRequest request) {
        deletes.delete(userId, request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}

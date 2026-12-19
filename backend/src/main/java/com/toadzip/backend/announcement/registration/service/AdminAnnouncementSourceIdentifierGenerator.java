package com.toadzip.backend.announcement.registration.service;

import com.toadzip.backend.announcement.domain.SourceKey;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class AdminAnnouncementSourceIdentifierGenerator {

    public String generateAnnouncementIdentifier() {
        return SourceKey.adminAnnouncement(UUID.randomUUID().toString()).value();
    }
}

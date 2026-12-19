package com.toadzip.backend.announcement.attachment.dto;

import com.toadzip.backend.announcement.attachment.domain.TemporaryAttachment;

public record AttachmentContent(String fileName, TemporaryAttachment file) {
}

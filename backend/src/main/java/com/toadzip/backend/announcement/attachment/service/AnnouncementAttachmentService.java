package com.toadzip.backend.announcement.attachment.service;

import com.toadzip.backend.announcement.attachment.domain.TemporaryAttachment;
import com.toadzip.backend.announcement.attachment.dto.AttachmentContent;
import com.toadzip.backend.announcement.attachment.dto.AttachmentSource;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException.Reason;
import com.toadzip.backend.announcement.attachment.repository.AnnouncementAttachmentRepository;
import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.home.domain.HomeListFile;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class AnnouncementAttachmentService {
    private final AnnouncementAttachmentRepository repository;
    private final AnnouncementAttachmentClient client;

    public AnnouncementAttachmentService(
            AnnouncementAttachmentRepository repository,
            AnnouncementAttachmentClient client
    ) {
        this.repository = repository;
        this.client = client;
    }

    // Materialize the source without holding a database transaction during the external request.
    public AttachmentContent read(long announcementId, long attachmentId, boolean download) {
        return read(repository.findPublicSource(announcementId, attachmentId), download);
    }

    /** 관리자 PDF 추출은 아직 공개되지 않은 미확정 공고의 첨부도 PDF로 읽는다. */
    public AttachmentContent readForAdmin(long announcementId, long attachmentId) {
        return read(repository.findAdminSource(announcementId, attachmentId), false);
    }

    /** 매입임대 공고에 첨부된 주택목록 엑셀의 내용. 공개되지 않은 미확정 공고의 첨부도 읽는다. */
    public byte[] readHomeList(long announcementId, long attachmentId) {
        Optional<AttachmentSource> source = repository.findAdminSource(announcementId, attachmentId)
                .filter(found -> HomeListFile.isNamed(found.fileName()));
        try (TemporaryAttachment file = read(source, true).file()) {
            if (file.size() > HomeListFile.MAX_BYTES) {
                throw new AttachmentUnavailableException(Reason.TOO_LARGE);
            }
            ByteArrayOutputStream content = new ByteArrayOutputStream();
            file.transferTo(content);
            return content.toByteArray();
        } catch (IOException exception) {
            throw new AttachmentUnavailableException(Reason.UPSTREAM_FAILURE);
        }
    }

    private AttachmentContent read(Optional<AttachmentSource> found, boolean download) {
        AttachmentSource source = found.orElseThrow(() -> new AttachmentUnavailableException(Reason.NOT_FOUND));
        TemporaryAttachment file = client.read(source.fileUrl());
        try {
            byte[] bytes = file.prefix();
            String prefix = new String(bytes, StandardCharsets.UTF_8).stripLeading().toLowerCase(Locale.ROOT);
            if (download && (prefix.contains("<!doctype html") || prefix.contains("<html"))) {
                throw new AttachmentUnavailableException(Reason.UPSTREAM_FAILURE);
            }
            if (!download && !isPdf(bytes)) {
                throw new AttachmentUnavailableException(Reason.NOT_PDF);
            }
            return new AttachmentContent(source.fileName(), file);
        } catch (IOException | RuntimeException exception) {
            try {
                file.close();
            } catch (IOException cleanupFailure) {
                exception.addSuppressed(cleanupFailure);
            }
            if (exception instanceof AttachmentUnavailableException unavailable) {
                throw unavailable;
            }
            throw new AttachmentUnavailableException(Reason.UPSTREAM_FAILURE);
        }
    }

    private boolean isPdf(byte[] bytes) {
        return bytes.length >= 5 && "%PDF-".equals(new String(bytes, 0, 5, StandardCharsets.US_ASCII));
    }
}

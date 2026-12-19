package com.toadzip.backend.announcement.attachment.controller;

import static com.toadzip.backend.TestInstants.FIXED_NOW;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.domain.TemporaryAttachment;
import com.toadzip.backend.announcement.attachment.exception.AttachmentUnavailableException;
import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.fixture.AnnouncementFixture;
import com.toadzip.backend.housing.domain.RentalType;
import jakarta.persistence.EntityManager;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@Transactional
@AutoConfigureMockMvc
@ActiveProfiles("test")
@SpringBootTest(properties = "spring.main.web-application-type=servlet")
class AnnouncementAttachmentIntegrationTest {
    private static final String SOURCE = "https://apply.lh.or.kr/lhapply/lhFile.do?fileid=1";
    private static final byte[] PDF = "%PDF-1.7 example".getBytes(StandardCharsets.US_ASCII);
    @Autowired private MockMvc mockMvc;
    @Autowired private EntityManager entityManager;
    @MockitoBean private AnnouncementAttachmentClient client;
    private Announcement announcement;
    private AnnouncementAttachment attachment;

    @BeforeEach
    void setUp() {
        announcement = AnnouncementFixture.announcement()
                .sourceAnnouncementIdentifier("ADMIN_ENTRY-ANNOUNCEMENT-" + UUID.randomUUID())
                .name("첨부 테스트")
                .supplyType(RentalType.HAPPY_HOUSING)
                .postedDate(LocalDate.of(2026, 9, 28))
                .applicationPeriod(LocalDate.of(2026, 9, 29), LocalDate.of(2026, 10, 1))
                .winnerAnnouncementDate(LocalDate.of(2026, 10, 10))
                .originalUrl("https://apply.lh.or.kr/notice")
                .build();
        entityManager.persist(announcement);
        attachment = AnnouncementAttachment.create(announcement, "공고문.pdf", AttachmentType.ANNOUNCEMENT, SOURCE, 0);
        entityManager.persist(attachment);
        entityManager.flush();
        stub(PDF);
    }

    @Test
    void 미리보기는_인증없이_PDF_inline과_정확한_본문을_반환한다() throws Exception {
        mockMvc.perform(request()).andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", startsWith("inline;")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(PDF));
    }

    @Test
    void 다운로드는_원본_형식과_무관하게_attachment로_반환한다() throws Exception {
        stub(new byte[] {1, 2, 3});
        mockMvc.perform(request().param("download", "true")).andExpect(status().isOk())
                .andExpect(content().contentType("application/octet-stream"))
                .andExpect(header().string("Content-Disposition", startsWith("attachment;")))
                .andExpect(content().bytes(new byte[] {1, 2, 3}));
    }

    @Test
    void 다른_공고의_첨부파일은_찾을_수_없다() throws Exception {
        mockMvc.perform(get("/api/v1/announcements/{id}/attachments/{attachmentId}/content",
                        Long.MAX_VALUE, attachment.getId()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ATTACHMENT_NOT_FOUND"));
        verifyNoInteractions(client);
    }

    @Test
    void 삭제된_공고의_첨부파일은_다운로드할_수_없다() throws Exception {
        announcement.moveToTrash(FIXED_NOW);
        entityManager.flush();
        mockMvc.perform(request().param("download", "true")).andExpect(status().isNotFound());
        verifyNoInteractions(client);
    }

    @Test
    void 미확정_공고의_첨부는_공개_경로로_볼_수_없고_관리자만_PDF로_미리본다() throws Exception {
        announcement = AnnouncementFixture.announcement().unconfirmed().build();
        entityManager.persist(announcement);
        attachment = AnnouncementAttachment.create(announcement, "공고문.pdf", AttachmentType.ANNOUNCEMENT, SOURCE, 0);
        entityManager.persist(attachment);
        entityManager.flush();
        entityManager.clear();
        String adminPath = "/api/admin/announcements/{id}/attachments/{attachmentId}/content";

        mockMvc.perform(request()).andExpect(status().isNotFound());
        mockMvc.perform(get(adminPath, announcement.getId(), attachment.getId())).andExpect(status().isUnauthorized());
        mockMvc.perform(get(adminPath, announcement.getId(), attachment.getId()).with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                .andExpect(content().bytes(PDF));
    }

    @Test
    void 비PDF는_미리보기_오류를_JSON으로_반환한다() throws Exception {
        stub("<html>error</html>".getBytes(StandardCharsets.US_ASCII));
        mockMvc.perform(request()).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("ATTACHMENT_NOT_PDF"));
    }

    @Test
    void 외부_파일_오류는_성공한_파일로_위장하지_않는다() throws Exception {
        Mockito.doThrow(new AttachmentUnavailableException(
                AttachmentUnavailableException.Reason.UPSTREAM_FAILURE)).when(client).read(SOURCE);
        mockMvc.perform(request()).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("ATTACHMENT_UPSTREAM_FAILURE"));
    }

    private void stub(byte[] bytes) {
        Mockito.doAnswer(invocation -> {
            var file = new TemporaryAttachment(() -> {});
            file.append(ByteBuffer.wrap(bytes));
            return file;
        }).when(client).read(SOURCE);
    }

    private MockHttpServletRequestBuilder request() {
        return get("/api/v1/announcements/{id}/attachments/{attachmentId}/content",
                announcement.getId(), attachment.getId());
    }
}

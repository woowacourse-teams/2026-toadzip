package com.toadzip.backend.announcement.attachment.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toadzip.backend.announcement.attachment.domain.AnnouncementAttachment;
import com.toadzip.backend.announcement.attachment.domain.AttachmentType;
import com.toadzip.backend.announcement.attachment.domain.TemporaryAttachment;
import com.toadzip.backend.announcement.attachment.repository.external.AnnouncementAttachmentClient;
import com.toadzip.backend.announcement.domain.Announcement;
import com.toadzip.backend.announcement.domain.AnnouncementFixture;
import com.toadzip.backend.global.config.IntegrationTest;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 첨부를 기관 서버에서 받고 사용자에게 내려보내는 동안 DB 연결을 풀에 돌려주는지 본다. 테스트 트랜잭션으로 감싸면 그 연결이 계속 잡혀
 * 있어 볼 수 없으므로 준비물을 커밋해 두고 부른다.
 */
@IntegrationTest
class AnnouncementAttachmentConnectionIntegrationTest {
    private static final String SOURCE = "https://apply.lh.or.kr/lhapply/lhFile.do?fileid=1";
    private static final byte[] PDF = "%PDF-1.7 example".getBytes(StandardCharsets.US_ASCII);

    @Autowired private MockMvc mockMvc;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private DataSource dataSource;
    @Autowired private AnnouncementAttachmentClient client;

    @Test
    void 첨부를_받아_내려보내는_동안_DB_연결을_잡지_않는다() throws Exception {
        AnnouncementAttachment attachment = committedAttachment();
        List<Integer> heldConnections = new ArrayList<>();
        doAnswer(call -> {
            heldConnections.add(activeConnections());
            var file = new TemporaryAttachment(() -> heldConnections.add(activeConnections()));
            file.append(ByteBuffer.wrap(PDF));
            return file;
        }).when(client).read(SOURCE);

        mockMvc.perform(get("/api/v1/announcements/{id}/attachments/{attachmentId}/content",
                        attachment.getAnnouncement().getId(), attachment.getId()))
                .andExpect(status().isOk()).andExpect(content().bytes(PDF));

        // 기관 서버를 부를 때와 사용자에게 다 내려보내고 파일을 닫을 때
        assertThat(heldConnections).containsExactly(0, 0);
    }

    private AnnouncementAttachment committedAttachment() {
        return new TransactionTemplate(transactionManager).execute(status -> {
            Announcement announcement = AnnouncementFixture.announcement().build();
            entityManager.persist(announcement);
            var attachment = AnnouncementAttachment.create(announcement, "공고문.pdf", AttachmentType.ANNOUNCEMENT,
                    SOURCE, 0);
            entityManager.persist(attachment);
            return attachment;
        });
    }

    private int activeConnections() {
        return ((HikariDataSource) dataSource).getHikariPoolMXBean().getActiveConnections();
    }
}

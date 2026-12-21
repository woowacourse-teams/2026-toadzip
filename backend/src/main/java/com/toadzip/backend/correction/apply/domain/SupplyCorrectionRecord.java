package com.toadzip.backend.correction.apply.domain;

import com.toadzip.backend.datachange.exception.AdminDataConflictException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import static lombok.AccessLevel.PROTECTED;

@Getter
@Entity
@Table(name = "admin_supply_corrections")
@NoArgsConstructor(access = PROTECTED)
@EntityListeners(AuditingEntityListener.class)
public class SupplyCorrectionRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, unique = true) private UUID operationId;
    @Column(nullable = false) private long announcementId;
    @Column(nullable = false, length = 64) private String requestHash;
    @Column(nullable = false) private long changeId;
    @Column(nullable = false) private long appliedVersion;
    @CreatedDate @Column(nullable = false) private Instant createdAt;

    public SupplyCorrectionRecord(UUID operationId, long announcementId, String requestHash,
            long changeId, long appliedVersion) {
        this.operationId = operationId;
        this.announcementId = announcementId;
        this.requestHash = requestHash;
        this.changeId = changeId;
        this.appliedVersion = appliedVersion;
    }

    /** 같은 작업 번호로 다시 들어온 적용이 처음 적용한 공고·변경 내용과 같은지 확인한다. 다르면 새 미리보기를 만들게 거절한다. */
    public void verifyReplay(long announcementId, String requestHash) {
        if (this.announcementId != announcementId || !this.requestHash.equals(requestHash)) {
            throw new AdminDataConflictException("같은 작업 번호에 다른 변경 내용이 있습니다. 새 미리보기를 만드세요.");
        }
    }
}

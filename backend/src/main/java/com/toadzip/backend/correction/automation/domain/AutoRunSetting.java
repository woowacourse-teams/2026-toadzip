package com.toadzip.backend.correction.automation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import static lombok.AccessLevel.PROTECTED;

/**
 * 관리자가 운영 중에 바꾼 공고 자동 수집·PDF 자동 추출 켜짐 여부. 한 행(id 1)만 둔다. 행이 없으면 아무도 바꾸지 않은 것이라
 * 환경 변수 기본값을 쓴다. 쓰기는 AutoRunSettingRepository.save의 upsert로만 한다.
 * 테이블 이름은 PDF 자동 추출만 다루던 때 것이다. 테이블 이름을 바꾸면 무중단 배포의 이전 백엔드가 이 테이블을 읽지 못해 그대로 둔다.
 */
@Getter
@Entity
@Table(name = "pdf_auto_extraction_settings")
@NoArgsConstructor(access = PROTECTED)
public class AutoRunSetting {
    public static final short ID = 1;

    @Id private Short id;
    @Column(nullable = false) private boolean enabled;
    @Column(nullable = false) private String updatedBy;
    @Column(nullable = false) private Instant updatedAt;
}

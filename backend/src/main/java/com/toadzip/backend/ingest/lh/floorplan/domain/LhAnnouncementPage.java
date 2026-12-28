package com.toadzip.backend.ingest.lh.floorplan.domain;

import static lombok.AccessLevel.PROTECTED;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * LH 공고 웹페이지 하나에서 읽은 단지별 평면도 원천. 페이지를 읽지 못하면 횟수만 세고 앞서 읽은 값은 그대로 둔다.
 */
@Getter
@Entity
@Table(name = "lh_announcement_pages")
@NoArgsConstructor(access = PROTECTED)
public class LhAnnouncementPage {

    /** 읽지 못한 페이지는 하루 간격으로 다시 받고, 이만큼 이어서 읽지 못하면 목록이 바뀌거나 관리자가 직접 수집할 때까지 받지 않는다. */
    private static final int MAX_CONSECUTIVE_FAILURES = 3;
    private static final Duration RETRY_AFTER = Duration.ofDays(1);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 100)
    private String panId;

    /** 받을 때 본 공고 목록 행의 변경 시각. */
    @Column(nullable = false)
    private Instant catalogChangedAt;

    @Column(nullable = false)
    private Instant attemptedAt;

    @Column(nullable = false)
    private int consecutiveFailures;

    /** 평면도가 있는 단지({@link LhPageComplex})의 JSON 배열. */
    @Column(nullable = false, columnDefinition = "text")
    private String complexes;

    public static LhAnnouncementPage of(String panId) {
        LhAnnouncementPage page = new LhAnnouncementPage();
        page.panId = panId;
        page.complexes = "[]";
        return page;
    }

    public void collected(String complexes, Instant catalogChangedAt, Instant now) {
        attempted(catalogChangedAt, now);
        this.complexes = complexes;
        consecutiveFailures = 0;
    }

    public void unreadable(Instant catalogChangedAt, Instant now) {
        if (!catalogChangedAt.equals(this.catalogChangedAt)) {
            consecutiveFailures = 0;
        }
        consecutiveFailures++;
        attempted(catalogChangedAt, now);
    }

    public boolean needsCollection(Instant catalogChangedAt, Instant now) {
        if (catalogChangedAt.isAfter(this.catalogChangedAt)) {
            return true;
        }
        return consecutiveFailures > 0 && consecutiveFailures < MAX_CONSECUTIVE_FAILURES
                && !now.isBefore(attemptedAt.plus(RETRY_AFTER));
    }

    /** 마지막으로 받았을 때 읽지 못했는지. */
    public boolean isUnreadable() {
        return consecutiveFailures > 0;
    }

    private void attempted(Instant catalogChangedAt, Instant now) {
        this.catalogChangedAt = catalogChangedAt;
        attemptedAt = now;
    }
}

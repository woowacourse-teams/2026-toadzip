package com.toadzip.backend.correction.publication.repository;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PdfPublicationDecisions {
    private final JdbcClient jdbc;

    public List<Long> pending() {
        return jdbc.sql("""
                SELECT j.id FROM ai_jobs j LEFT JOIN pdf_publication_decisions d ON d.job_id = j.id
                WHERE j.request_source = 'BATCH' AND j.status = 'SUCCEEDED' AND j.input -> 'publication' IS NOT NULL
                  AND d.job_id IS NULL ORDER BY j.id LIMIT 10
                """).query(Long.class).list();
    }

    public boolean claim(long job) {
        return jdbc.sql("""
                SELECT id FROM ai_jobs WHERE id = ? AND request_source = 'BATCH' AND status = 'SUCCEEDED'
                  AND NOT EXISTS (SELECT 1 FROM pdf_publication_decisions WHERE job_id = ?)
                FOR UPDATE SKIP LOCKED
                """).params(job, job).query(Long.class).optional().isPresent();
    }

    public boolean isLatest(long job, long announcement) {
        return jdbc.sql("SELECT NOT EXISTS (SELECT 1 FROM ai_jobs WHERE announcement_id = ? AND id > ?)")
                .params(announcement, job).query(Boolean.class).single();
    }

    public void record(long job, String outcome, String reason, Long version, String eligibility) {
        jdbc.sql("""
                INSERT INTO pdf_publication_decisions(job_id, outcome, reason, published_version, eligibility_status)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (job_id) DO NOTHING
                """).params(job, outcome, reason, version, eligibility).update();
    }

    public record ReviewItem(long jobId, long announcementId, String name, String reason, boolean eligibilityOnly) {}

    /**
     * 신청자격 검수(eligibility_only)는 공고만 공개되고 신청자격이 남은 예전 결정이다. 지금은 공고와 신청자격을 함께 공개해 새로 생기지
     * 않는다. PENDING은 따로 공개하던 이전 버전이 남긴 대기 결정으로, 처리하는 곳이 없어 REVIEW와 같이 보인다(배포 중 이전 버전이 쓴 것 포함).
     */
    public List<ReviewItem> reviewQueue(long before) {
        return jdbc.sql("""
                SELECT d.job_id, a.id AS announcement_id, a.name, d.reason,
                       d.eligibility_status IN ('REVIEW', 'PENDING') AS eligibility_only
                FROM pdf_publication_decisions d
                JOIN ai_jobs j ON j.id = d.job_id JOIN announcements a ON a.id = j.announcement_id
                WHERE d.job_id < ? AND NOT a.admin_deleted
                  AND ((d.outcome IN ('REVIEW', 'WOULD_PUBLISH', 'WOULD_CONFIRM') AND a.supply_confirmed_at IS NULL)
                    OR (d.eligibility_status IN ('REVIEW', 'PENDING') AND NOT EXISTS
                      (SELECT 1 FROM basic_comparison_rule_sets r WHERE r.announcement_id=a.id AND r.status='PUBLISHED')))
                  AND NOT EXISTS (SELECT 1 FROM ai_jobs newer WHERE newer.announcement_id=a.id AND newer.id>j.id)
                ORDER BY d.job_id DESC LIMIT 21
                """).param(before).query((rs, n) -> new ReviewItem(rs.getLong("job_id"), rs.getLong("announcement_id"),
                        rs.getString("name"), rs.getString("reason"), rs.getBoolean("eligibility_only"))).list();
    }
}

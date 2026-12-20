-- 공고문이 당첨자를 '자격 검증 후 개별 안내'하는 공고는 당첨자 발표일이 없으므로 공개 공고의 필수값에서 뺀다.
ALTER TABLE announcements DROP CONSTRAINT ck_announcements_published_required;
ALTER TABLE announcements ADD CONSTRAINT ck_announcements_published_required
    CHECK (lifecycle_state <> 'CONFIRMED' OR (application_start_date IS NOT NULL
        AND application_end_date IS NOT NULL
        AND supply_type IS NOT NULL AND recruitment_type IS NOT NULL));

-- 공고 수명주기를 칸 하나(lifecycle_state)로 둔다. 미확정(원천 따름·비공개), 확정 대기(사람이 확정·비공개), 확정(공개)이다.
-- 기관 원천 공고는 모두 미확정으로 들어오고 공개는 곧 확정이다. 이미 공개된 공고는 손대지 않은 LH 공고도 확정으로 둔다.
ALTER TABLE announcements ADD COLUMN lifecycle_state varchar(20);
UPDATE announcements SET lifecycle_state = CASE
    WHEN release_status = 'PUBLISHED' THEN 'CONFIRMED'
    WHEN admin_modified OR supply_confirmed_at IS NOT NULL THEN 'CONFIRMED_PENDING'
    ELSE 'UNCONFIRMED'
END;
-- 기본값은 옛 공개 상태 기본값(PUBLISHED)과 같은 뜻이다. 엔티티는 늘 상태를 넣는다.
ALTER TABLE announcements ALTER COLUMN lifecycle_state SET DEFAULT 'CONFIRMED';
ALTER TABLE announcements ALTER COLUMN lifecycle_state SET NOT NULL;
ALTER TABLE announcements ADD CONSTRAINT ck_announcements_lifecycle_state
    CHECK (lifecycle_state IN ('UNCONFIRMED', 'CONFIRMED_PENDING', 'CONFIRMED'));

-- 공개 상태(release_status)는 수명주기에서 계산하는 칸으로 남겨, 공개 공고만 읽는 조회가 그대로 쓴다.
DROP TRIGGER comparison_announcement_changed ON announcements;
ALTER TABLE announcements DROP CONSTRAINT ck_announcements_published_required;
ALTER TABLE announcements DROP CONSTRAINT ck_announcements_release_status;
ALTER TABLE announcements DROP COLUMN release_status;
ALTER TABLE announcements ADD COLUMN release_status varchar(20) GENERATED ALWAYS AS (
    CASE WHEN lifecycle_state = 'CONFIRMED' THEN 'PUBLISHED' ELSE 'UNCONFIRMED' END) STORED;

-- 필수값 NOT NULL은 공개 공고에만 건다.
ALTER TABLE announcements ADD CONSTRAINT ck_announcements_published_required
    CHECK (lifecycle_state <> 'CONFIRMED' OR (application_start_date IS NOT NULL
        AND application_end_date IS NOT NULL AND winner_announcement_date IS NOT NULL
        AND supply_type IS NOT NULL AND recruitment_type IS NOT NULL));

-- 계산 칸은 UPDATE 대상이 되지 않으므로 비교 공고 재확인 트리거는 수명주기 칸 변경으로 건다. 함수는 그대로 공개 상태를 비교한다.
CREATE TRIGGER comparison_announcement_changed AFTER INSERT OR DELETE OR
    UPDATE OF previous_announcement_id, lifecycle_state, status, admin_deleted,
        application_start_date, application_end_date, application_schedule_reviewed ON announcements
    FOR EACH ROW EXECUTE FUNCTION comparison_announcement_changed();

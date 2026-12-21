-- 지원을 종료한 마이홈 공고 정제가 만든 공고(원천 공고 식별자가 LH:·GH:·SH:·ADMIN_ENTRY- 원천 키가 아닌 공고)를 지운다.
-- 공고 원천 키(SourceKey)는 이 네 종류만 읽으므로, 남겨 두면 출처를 판정할 수 없다.
-- LH 공고 ID가 붙은 공고는 LH 공고 정제가 다시 만든다. 다만 LH 상세 수집은 접수 중이거나 마감 뒤 30일 안의 공고만 받으므로
-- (ingest.lh-announcement-recent-ended-window) 그보다 오래 전에 마감한 공고는 다시 만들지 않는다. 과거 공고는 다시 수집하지 않기로 했다.
-- 관리자가 휴지통에 넣은 공고도 지운다. LH 정제는 같은 LH 공고 ID의 공고가 모두 휴지통이면 새로 만들지 않는데, 이 행이 사라지면
-- 다시 만들 수 있다. 운영 복제본(12-08)의 해당 공고 4건은 모두 마감 뒤 30일이 지나 다시 수집되지 않는다.
-- 지울 공고를 이전 공고로 가리키는 정정·취소공고도 함께 지운다. 정정·취소공고는 이전 공고가 있어야 하고, 기간 안이면 LH 정제가
-- 원공고와 함께 다시 만들고 다시 잇는다.
-- 외래 키가 ON DELETE CASCADE인 하위 행(공고 단지·공급 대상·임대 조건·모집 수·PDF 추출·AI 작업·비교 규칙 등)은 공고와 함께 지워진다.
-- 외래 키가 없거나 삭제를 막는 참조는 먼저 지운다. 수집·정제 실패와 실행 이력은 지난 기록이라 남긴다.

CREATE TEMPORARY TABLE retired_myhome_announcements ON COMMIT DROP AS
WITH RECURSIVE retired(id) AS (
    SELECT id
    FROM announcements
    -- SourceKey.parse와 같은 기준: 원천 접두사 뒤 ID가 비어 있거나 공백뿐이면 원천 키가 아니다.
    WHERE source_announcement_identifier !~ '^(LH:|GH:|SH:|ADMIN_ENTRY-).*\S'
    UNION
    SELECT revision.id
    FROM announcements revision
    JOIN retired ON revision.previous_announcement_id = retired.id
)
SELECT id FROM retired;

-- 외래 키가 없는 참조: 지운 공고로 가는 알림·공고 알림 구독과 다른 공고 결과에 남은 최신 공고 캐시.
-- 알림 관심 이벤트(notification_interest_events)는 지난 기록이라 남긴다.
DELETE FROM user_notifications WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM notification_outbox_events WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM notification_subscriptions
WHERE target_type = 'ANNOUNCEMENT'
  AND target_id IN (SELECT id::text FROM retired_myhome_announcements);
DELETE FROM comparison_latest_results WHERE resolved_announcement_id IN (SELECT id FROM retired_myhome_announcements);

-- 삭제를 막는 외래 키. 공급 행은 공고 단지 삭제도 막으므로 공고보다 먼저 지운다.
DELETE FROM supply_rows WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM admin_announcement_imports WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM admin_supply_corrections WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM admin_supply_reviews WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM announcement_application_schedules WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM announcement_attachments WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM announcement_schedules WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);
DELETE FROM favorite_announcements WHERE announcement_id IN (SELECT id FROM retired_myhome_announcements);

DELETE FROM announcements WHERE id IN (SELECT id FROM retired_myhome_announcements);

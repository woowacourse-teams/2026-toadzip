-- 관심 지역 알림마다 '내 조건에 맞는 공고만' 받을 수 있다. 기존 구독은 지금처럼 모든 새 공고를 받는다.
ALTER TABLE notification_subscriptions
    ADD COLUMN eligible_only BOOLEAN NOT NULL DEFAULT false,
    ADD CONSTRAINT ck_notification_subscription_eligible_only CHECK (NOT eligible_only OR target_type = 'REGION');

-- 회원 한 명에게만 보내는 알림. 회원을 지우면 그 회원의 판정에서 나온 이벤트도 함께 지운다.
ALTER TABLE notification_outbox_events
    ADD COLUMN recipient_user_id BIGINT REFERENCES users(id) ON DELETE CASCADE;
CREATE INDEX idx_notification_outbox_recipient ON notification_outbox_events(recipient_user_id)
    WHERE recipient_user_id IS NOT NULL;

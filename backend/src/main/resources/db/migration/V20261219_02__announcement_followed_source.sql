-- LH 전용 원천 연결 칸을 기관 공통의 '따르는 원천' 칸으로 바꾼다. 값은 LH 공고 ID 대신 원천 키(LH:{공고 ID})로 담고,
-- LH 공고 ID가 없던 공고는 처음 만든 원천을 따르므로 자기 원천 키로 채운다.
ALTER TABLE announcements RENAME COLUMN lh_pan_id TO followed_source_key;
UPDATE announcements SET followed_source_key = CASE
    WHEN followed_source_key IS NULL THEN source_announcement_identifier
    ELSE 'LH:' || followed_source_key
END;
ALTER TABLE announcements ALTER COLUMN followed_source_key SET NOT NULL;

ALTER TABLE announcements RENAME COLUMN previous_lh_pan_id TO previous_followed_source_key;
UPDATE announcements SET previous_followed_source_key = 'LH:' || previous_followed_source_key
WHERE previous_followed_source_key IS NOT NULL;

ALTER TABLE announcements RENAME COLUMN lh_pan_id_reviewed TO followed_source_confirmed;

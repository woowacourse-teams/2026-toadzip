-- 공고 정제 실패가 기관마다 다른 칸(SH·GH 공고 원천 식별자, LH 공고 ID)에 남기던 원천 공고를 원천 키 한 칸으로 모은다.
-- LH는 공고 ID에 'LH:'를 붙인 원천 키다. 원천을 읽지 못한 실패(SOURCE_LOOKUP_FAILED)는 두 칸 모두 비어 있어 그대로 비운다.
ALTER TABLE announcement_refinement_failures ADD COLUMN source_announcement_key varchar(255);

UPDATE announcement_refinement_failures
SET source_announcement_key = COALESCE(source_announcement_identifier, 'LH:' || pan_id)
WHERE source_announcement_identifier IS NOT NULL OR pan_id IS NOT NULL;

ALTER TABLE announcement_refinement_failures DROP COLUMN source_announcement_identifier;
ALTER TABLE announcement_refinement_failures DROP COLUMN pan_id;

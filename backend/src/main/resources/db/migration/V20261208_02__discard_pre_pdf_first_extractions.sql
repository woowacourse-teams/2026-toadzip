-- 공고문으로 확정하기 전 공고의 끝난 PDF 추출 작업을 지워 새 워커가 다시 추출하게 한다.
-- 지금까지의 추출은 기관 공급 행을 함께 보고 읽은 값이라, 공고문만 읽는 새 추출과 결과가 다르다.
-- 처리 단계는 공고의 마지막 추출 작업으로 정하므로(AnnouncementProcessingStageSql) 작업을 지우면 '추출 전'으로 돌아가고,
-- 마감 전 공고는 자동 추출이 다시 넣는다. 자동 공개 결정(pdf_publication_decisions)은 작업과 함께 지워진다(ON DELETE CASCADE).
--   1. PDF 보정 임시저장을 지운다. 임시저장은 추출 결과를 담고 있어(불러온 '이전 결과'는 extraction_id 없이 저장된다) 남기면
--      복원할 때 옛 추출 값이 되살아난다.
--   2. 끝난(SUCCEEDED·FAILED) 추출 작업을 지운다. 진행 중인 작업은 새 워커가 처리하도록 둔다.
-- 배포 전에 AI 워커를 멈춰야 한다(docs/operations/deployment.md '실행 중인 백엔드가 쓸 수 없는 마이그레이션' 3단계). 이전 워커가
-- 돌고 있으면 남긴 작업이나 다시 들어간 작업을 옛 방식으로 끝내, 그 공고는 다시 추출되지 않는다.
-- 확정한 공고는 공급표가 이미 정본이라 추출 작업과 결정을 그대로 둔다.

DELETE FROM announcement_correction_drafts draft
USING announcements a
WHERE a.id = draft.announcement_id
  AND a.supply_confirmed_at IS NULL;

DELETE FROM ai_jobs job
USING announcements a
WHERE a.id = job.announcement_id
  AND a.supply_confirmed_at IS NULL
  AND job.kind = 'ANNOUNCEMENT_PDF_EXTRACTION'
  AND job.status IN ('SUCCEEDED', 'FAILED');

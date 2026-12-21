-- LH 원천의 정정·취소 사유는 255자를 넘기도 한다(운영 원천에 265자 사유가 있다). 넘치는 공고는 정제 저장이 실패해 같은 원천으로 다시
-- 시도해도 계속 빠지므로, 사유를 자르지 않고 온전히 보존하도록 길이 제한을 없앤다.
ALTER TABLE announcements ALTER COLUMN correction_cancellation_reason TYPE text;

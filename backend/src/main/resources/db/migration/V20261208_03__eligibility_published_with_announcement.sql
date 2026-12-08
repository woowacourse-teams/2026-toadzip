-- 자동 공개는 이제 공고와 신청자격을 한 트랜잭션에서 함께 공개한다. 신청자격을 나중에 따로 공개하던 대기 상태(PENDING)를
-- 처리하는 코드가 없어지므로, 남은 대기 결정은 검수함의 신청자격 검수(REVIEW)로 옮긴다. 이 공고들은 공고만 공개된 상태라
-- 운영자가 신청자격을 확인해 공개해야 한다. 이미 공개한 신청자격이 있는 공고는 검수함이 보이지 않는다.
UPDATE pdf_publication_decisions
SET eligibility_status = 'REVIEW',
    reason = '공고 보정 완료 · 신청자격을 함께 공개하지 못했습니다. 신청자격 조건과 대상 연결을 확인하세요.'
WHERE eligibility_status = 'PENDING';

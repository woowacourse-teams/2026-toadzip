-- 공고의 공급유형에 매입임대를 더한다. 나머지 값은 V20261107_03과 같다. 단지의 공급유형에는 제약이 없다.
-- 되돌리기: 매입임대 공고(수집하면 저장된다)나 건물(주택목록을 저장하면 등록된다)이 하나라도 있으면 이전 버전은 그 행이 든 목록과 지도를 통째로
-- 읽지 못한다. 되돌리기 전에 실행할 SQL은 docs/operations/deployment.md에 있다.
ALTER TABLE announcements DROP CONSTRAINT announcements_supply_type_check;

ALTER TABLE announcements ADD CONSTRAINT announcements_supply_type_check CHECK (supply_type IN (
    'HAPPY_HOUSING',
    '행복주택',
    'NATIONAL_RENTAL',
    '국민임대',
    'PERMANENT_RENTAL',
    '영구임대',
    'PUBLIC_RENTAL',
    '공공임대',
    'PUBLIC_RENTAL_50Y',
    '50년공공임대',
    'INTEGRATED_PUBLIC_RENTAL',
    '통합공공임대',
    'REDEVELOPMENT_RENTAL',
    '재개발임대',
    'LONG_TERM_JEONSE',
    '장기전세',
    'PURCHASED_RENTAL',
    '매입임대',
    'ETC',
    '기타'
));

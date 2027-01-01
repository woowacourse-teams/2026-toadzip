-- 주택군으로 묶어 신청받는 집인지 저장한다. 아니면 이 집에 따로 신청한다. 모집단위의 이름은 관리자가 고칠 수 있어 이름으로는 가릴 수 없다.
-- 앞서 저장한 집은 모집단위의 이름이 그 집의 동·호와 같으면 따로 신청하는 집이다.
-- 되돌리기: 이전 버전은 이 열을 채우지 않아 주택목록 저장에 실패한다. 조회는 그대로다.
-- 값은 새 버전이 늘 채우므로 기본값은 앞서 저장한 행을 채우는 데만 쓰고 뗀다.
ALTER TABLE recruited_homes ADD COLUMN grouped BOOLEAN NOT NULL DEFAULT TRUE;

UPDATE recruited_homes home
SET grouped = supply_row.housing_type_name
        <> CASE WHEN home.building_dong = '' THEN '' ELSE home.building_dong || '동 ' END || home.unit_number || '호'
FROM supply_rows supply_row
WHERE supply_row.id = home.supply_row_id;

ALTER TABLE recruited_homes ALTER COLUMN grouped DROP DEFAULT;

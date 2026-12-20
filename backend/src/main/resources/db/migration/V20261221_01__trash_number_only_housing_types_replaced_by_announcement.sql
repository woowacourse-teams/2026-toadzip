-- 마이홈은 전용면적이 같은 여러 주택타입(25A·25B)을 숫자만 있는 형명 하나('25')로 합쳐 적는다. 공고문(PDF) 보정이 같은 단지·같은 면적에
-- 주택형을 만들거나 고르면('25A', 면적으로 적은 '39.04', 같은 이름 '25') 같은 집이 단지에 두 번 보인다. PDF 공급표 저장은 이제 이런 숫자
-- 형명 주택형을 휴지통으로 옮기므로(ReplacedNumberOnlyTypes), 이미 저장된 공고가 남긴 중복도 같은 규칙으로 휴지통에 옮긴다. 휴지통이라
-- 관리자가 되살릴 수 있다. 공고에 없는 같은 면적 주택타입('25B')은 함께 화면에서 빠진다(공급정보는 공고문 PDF가 정본).
-- 숫자 형명: 휴지통 밖, 끝 '형'·신청자 표기를 뗀 형명이 숫자뿐('55', '055형', '55[청년]'), 관리자가 고치지 않았고 공고 값을 반영하지 않았으며
-- 어느 공급행도 쓰지 않는다. 휴지통 단지의 주택형은 옮기지 않는다.
-- 대신하는 주택형: 같은 단지의 휴지통 밖 다른 주택형으로, 전용면적(소수 둘째 자리)이 같고 공고문이 정한 주택형(삭제되지 않은 공고의
-- 공급행이 쓰거나 공고 값을 반영한 주택형)이다.
-- 운영 복제본(12-20)에서는 10단지 13개다.
WITH number_only AS (
    SELECT type.id, type.housing_complex_id, round(type.exclusive_area, 2) AS area
    FROM housing_types type
    JOIN housing_complexes complex ON complex.id = type.housing_complex_id
    WHERE type.admin_deleted = FALSE
      AND type.admin_modified = FALSE
      AND type.announcement_observed_at IS NULL
      AND complex.admin_deleted = FALSE
      -- HousingTypeNames.numberOnly와 같이 끝에 붙은 신청자 표기 묶음만(여러 개, 한 단계 중첩까지: '61[고령자(주거약자용)]') 뗀다.
      AND type.name ~ '^\s*[0-9]+\s*형?\s*([\(\[]([^\(\)\[\]]|[\(\[][^\(\)\[\]]*[\)\]])*[\)\]]\s*)*$'
      AND NOT EXISTS (SELECT 1 FROM supply_rows supply WHERE supply.housing_type_id = type.id)
),
announced AS (
    SELECT type.id, type.name, type.housing_complex_id, round(type.exclusive_area, 2) AS area
    FROM housing_types type
    WHERE type.admin_deleted = FALSE
      AND (type.announcement_observed_at IS NOT NULL
           OR EXISTS (SELECT 1 FROM supply_rows supply
                      JOIN announcements announcement ON announcement.id = supply.announcement_id
                      WHERE supply.housing_type_id = type.id AND announcement.admin_deleted = FALSE))
),
targets AS (
    SELECT number_only.id, min(announced.name) AS replaced_by
    FROM number_only
    JOIN announced ON announced.housing_complex_id = number_only.housing_complex_id
                  AND announced.id <> number_only.id
                  AND announced.area = number_only.area
    GROUP BY number_only.id
),
trashed AS (
    UPDATE housing_types type
    SET admin_deleted = TRUE, admin_modified = TRUE
    FROM targets
    WHERE type.id = targets.id
    RETURNING type.id, type.housing_complex_id, type.name, type.exclusive_area, type.total_household_count, targets.replaced_by
),
touched AS (
    UPDATE housing_complexes complex
    SET admin_updated_at = now(), version = complex.version + 1
    WHERE complex.id IN (SELECT housing_complex_id FROM trashed)
    RETURNING complex.id
)
INSERT INTO admin_data_changes (resource_type, resource_id, action, actor, occurred_at, before_value, after_value)
SELECT 'COMPLEX', trashed.housing_complex_id, 'DELETE_HOUSING_TYPE_REPLACED',
       'migration:V20261221_01', now(),
       jsonb_build_object('id', trashed.id, 'name', trashed.name, 'exclusiveArea', trashed.exclusive_area,
                          'householdCount', trashed.total_household_count, 'deleted', FALSE)::text,
       jsonb_build_object('id', trashed.id, 'name', trashed.name, 'exclusiveArea', trashed.exclusive_area,
                          'householdCount', trashed.total_household_count, 'deleted', TRUE,
                          'reason', '공고문 주택타입 ''' || trashed.replaced_by || '''와(과) 같은 집')::text
FROM trashed
WHERE EXISTS (SELECT 1 FROM touched WHERE touched.id = trashed.housing_complex_id);

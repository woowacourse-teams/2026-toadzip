-- 마이홈 원천이 한 단지를 여러 단지번호(hsmpSn)로 나눠 내려준 조각 단지를 하나로 합치고,
-- 휴지통 밖 단지에 (도로명주소, 공급유형, 단지명) 유니크를 건다. 주소와 단지명은 공백을 빼고 비교한다.
-- 합치는 규칙은 docs/features/ingest/complex-linking.md의 '원천이 나눈 같은 단지'를 따른다.

-- 1. 묶음: 휴지통 밖 단지 중 주소·공급유형·단지명이 같은 단지. 대표는 가장 작은 단지 ID다.
CREATE TEMPORARY TABLE split_complex_members ON COMMIT DROP AS
SELECT placed.id, placed.representative_id, FALSE AS named
FROM (
    SELECT complex.id,
           min(complex.id) OVER same_place AS representative_id,
           count(*) OVER same_place AS member_count
    FROM housing_complexes complex
    WHERE complex.admin_deleted = FALSE
    WINDOW same_place AS (
        PARTITION BY replace(complex.road_address, ' ', ''), complex.supply_type, replace(complex.name, ' ', '')
    )
) placed
WHERE placed.member_count > 1;

--    이름이 달라 위 규칙으로 묶이지 않는 SH 조각은 사람이 확인한 목록으로 합친다. 마이홈이 같은 건물을 소유 주체(서울리츠)나
--    지번을 붙인 이름으로 한 번 더 내려준 단지다. 마이홈 단지번호로 짝을 적고, 앞의 단지(리츠·지번 표기가 없는 이름)가 대표다.
--    두 단지가 모두 휴지통 밖에 있고 주소·공급유형이 같을 때만 합친다.
CREATE TEMPORARY TABLE named_complex_fragments (kept_identifier TEXT, absorbed_identifier TEXT) ON COMMIT DROP;
INSERT INTO named_complex_fragments (kept_identifier, absorbed_identifier) VALUES
    ('31243209:HAPPY_HOUSING', '31450349:HAPPY_HOUSING'), -- e편한세상 서울대입구_재건축 ← e편한세상서울대입구(봉천12-2)_서울리츠2호
    ('31338839:HAPPY_HOUSING', '31449978:HAPPY_HOUSING'), -- e편한세상 송파파크센트럴_재건축 ← e편한세상송파파크센트럴(거여2-2)_서울리츠2호
    ('31412043:HAPPY_HOUSING', '31428492:HAPPY_HOUSING'), -- e편한세상 청계센트럴포레 ← e편한세상 청계센트럴포레(용두5)_서울리츠2호
    ('31024740:LONG_TERM_JEONSE', '31024758:LONG_TERM_JEONSE'), -- 강남데시앙파크 ← 강남데시앙파크(서울리츠3호)
    ('31024721:LONG_TERM_JEONSE', '31024773:LONG_TERM_JEONSE'), -- 강일리버파크10단지 ← 강일리버파크10단지(서울리츠3호)
    ('31024719:LONG_TERM_JEONSE', '31024771:LONG_TERM_JEONSE'), -- 강일리버파크2단지 ← 강일리버파크2단지(서울리츠3호)
    ('31024720:LONG_TERM_JEONSE', '31024772:LONG_TERM_JEONSE'), -- 강일리버파크9단지 ← 강일리버파크9단지(서울리츠3호)
    ('31024727:LONG_TERM_JEONSE', '31024768:LONG_TERM_JEONSE'), -- 고덕리엔파크1단지 ← 고덕리엔파크1단지(서울리츠3호)
    ('31024728:LONG_TERM_JEONSE', '31024769:LONG_TERM_JEONSE'), -- 고덕리엔파크2단지 ← 고덕리엔파크2단지(서울리츠3호)
    ('31024729:LONG_TERM_JEONSE', '31024770:LONG_TERM_JEONSE'), -- 고덕리엔파크3단지 ← 고덕리엔파크3단지(서울리츠3호)
    ('31340577:HAPPY_HOUSING', '31450360:HAPPY_HOUSING'), -- 공덕SK리더스뷰_2단지 ← 공덕SK리더스뷰(마포로6)_서울리츠2호
    ('31274639:HAPPY_HOUSING', '31428488:HAPPY_HOUSING'), -- 노원센트럴푸르지오 ← 노원센트럴푸르지오(상계4)_서울리츠2호
    ('31833106:PUBLIC_RENTAL_5Y', '31833107:PUBLIC_RENTAL_5Y'), -- 리마크빌 구의 ← 리마크빌 구의(광진구 구의동 683)
    ('31024745:LONG_TERM_JEONSE', '31024765:LONG_TERM_JEONSE'), -- 마곡엠밸리14단지 ← 마곡지구14단지(서울리츠3호)
    ('31024744:LONG_TERM_JEONSE', '31024764:LONG_TERM_JEONSE'), -- 마곡엠밸리2단지 ← 마곡지구2단지(서울리츠3호)
    ('31024732:LONG_TERM_JEONSE', '31024762:LONG_TERM_JEONSE'), -- 상암월드컵파크 10단지(임대) ← 상암월드컵파크10단지(서울리츠3호)
    ('31024730:LONG_TERM_JEONSE', '31024760:LONG_TERM_JEONSE'), -- 상암월드컵파크 11단지(임대) ← 상암월드컵파크11단지(서울리츠3호)
    ('31024731:LONG_TERM_JEONSE', '31024761:LONG_TERM_JEONSE'), -- 상암월드컵파크 12단지(임대) ← 상암월드컵파크12단지(서울리츠3호)
    ('31024733:LONG_TERM_JEONSE', '31024759:LONG_TERM_JEONSE'), -- 상암월드컵파크 9단지 ← 상암월드컵파크9단지(서울리츠3호)
    ('31415874:HAPPY_HOUSING', '31428495:HAPPY_HOUSING'), -- 송파시그니처롯데캐슬 ← 송파시그니처롯데캐슬(거여2-1)_서울리츠2호
    ('31024734:LONG_TERM_JEONSE', '31024766:LONG_TERM_JEONSE'), -- 송파파크데일1단지 ← 송파파크데일1단지(서울리츠3호)
    ('31024735:LONG_TERM_JEONSE', '31024767:LONG_TERM_JEONSE'), -- 송파파크데일2단지 ← 송파파크데일2단지(서울리츠3호)
    ('31846360:PUBLIC_RENTAL_5Y', '31846361:PUBLIC_RENTAL_5Y'), -- 스타팰리스 이수 ← 스타팰리스 이수(동작구 사당동 1008-1)
    ('31024726:LONG_TERM_JEONSE', '31024755:LONG_TERM_JEONSE'), -- 신내데시앙 ← 신내데시앙(서울리츠3호)
    ('31024742:LONG_TERM_JEONSE', '31024756:LONG_TERM_JEONSE'), -- 신내데시앙포레 ← 신내데시앙포레(서울리츠3호)
    ('31024741:LONG_TERM_JEONSE', '31024757:LONG_TERM_JEONSE'), -- 신내우디안1단지 ← 신내우디안1단지(서울리츠3호)
    ('31024736:LONG_TERM_JEONSE', '31024754:LONG_TERM_JEONSE'), -- 신정이펜하우스1단지 ← 신정이펜하우스1단지(서울리츠3호)
    ('31024737:LONG_TERM_JEONSE', '31024753:LONG_TERM_JEONSE'), -- 신정이펜하우스2단지 ← 신정이펜하우스2단지(서울리츠3호)
    ('31024738:LONG_TERM_JEONSE', '31024752:LONG_TERM_JEONSE'), -- 신정이펜하우스3단지 ← 신정이펜하우스3단지(서울리츠3호)
    ('31024739:LONG_TERM_JEONSE', '31024751:LONG_TERM_JEONSE'), -- 신정이펜하우스4단지 ← 신정이펜하우스4단지(서울리츠3호)
    ('31797471:PUBLIC_RENTAL_5Y', '31797472:PUBLIC_RENTAL_5Y'), -- 어반허브 서울 스테이션 ← 어반허브 서울 스테이션(용산구 서계동 100-1)
    ('31856595:PUBLIC_RENTAL_5Y', '31856596:PUBLIC_RENTAL_5Y'), -- 에이트 플레이스 ← 에이트 플레이스(중랑구 묵동 8)
    ('31024725:LONG_TERM_JEONSE', '31024746:LONG_TERM_JEONSE'), -- 왕십리 주상복합 ← 왕십리주상복합(서울리츠3호)
    ('31024743:LONG_TERM_JEONSE', '31024750:LONG_TERM_JEONSE'), -- 천왕2지구2단지(임대) ← 천왕2지구2단지(서울리츠3호)
    ('31024723:LONG_TERM_JEONSE', '31024748:LONG_TERM_JEONSE'), -- 천왕이펜하우스3단지 ← 천왕이펜하우스3단지(서울리츠3호)
    ('31024724:LONG_TERM_JEONSE', '31024747:LONG_TERM_JEONSE'), -- 천왕이펜하우스5단지 ← 천왕이펜하우스5단지(서울리츠3호)
    ('31821450:PUBLIC_RENTAL_5Y', '31821449:PUBLIC_RENTAL_5Y'), -- 해링턴플레이스 노원 센트럴 ← 해링턴플레이스 노원 센트럴(노원구 상계동 690)
    ('31684647:PUBLIC_RENTAL_5Y', '31527243:PUBLIC_RENTAL_5Y'), -- 호반베르디움 스테이원 ← 호반베르디움 스테이원(은평구 대조동 241)
    ('31850366:PUBLIC_RENTAL_5Y', '31850367:PUBLIC_RENTAL_5Y'), -- 호반써밋 양재 ← 호반써밋 양재(서초구 양재동 산17-7)
    ('31225115:HAPPY_HOUSING', '31450350:HAPPY_HOUSING'), -- 휘경 SK VIEW아파트 ← 휘경SK뷰(휘경2)_서울리츠2호
    ('31343519:HAPPY_HOUSING', '31379768:HAPPY_HOUSING') -- 힐스테이트신촌 ← 힐스테이트신촌(북아현1-1)_서울리츠2호
;

INSERT INTO split_complex_members (id, representative_id, named)
SELECT member.id, kept.id, TRUE
FROM named_complex_fragments fragment
JOIN housing_complexes kept
    ON kept.source_complex_identifier = fragment.kept_identifier AND kept.admin_deleted = FALSE
JOIN housing_complexes absorbed
    ON absorbed.source_complex_identifier = fragment.absorbed_identifier AND absorbed.admin_deleted = FALSE
    AND absorbed.supply_type = kept.supply_type
    AND replace(absorbed.road_address, ' ', '') = replace(kept.road_address, ' ', '')
CROSS JOIN LATERAL (VALUES (kept.id), (absorbed.id)) member (id);

-- 2. 자동으로 정할 수 없는 묶음이 있으면 멈춘다. 관리자가 고친 단지나 공통 값이 서로 다른 단지는 어느 값을 남길지
--    사람이 정해야 하고, LH 세대수 결정은 단지마다 하나라 둘 이상이면 옮길 수 없다. 목록으로 합치는 묶음은 대표를 사람이
--    정했으므로 공통 값이 달라도 대표의 값을 남긴다. 한 단지가 두 묶음에 들면 어디로 합칠지 알 수 없다.
DO $$
DECLARE
    conflicting TEXT;
BEGIN
    SELECT string_agg(twice.id::text, ', ' ORDER BY twice.id)
    INTO conflicting
    FROM (SELECT member.id FROM split_complex_members member GROUP BY member.id HAVING count(*) > 1) twice;
    IF conflicting IS NOT NULL THEN
        RAISE EXCEPTION '한 단지가 합칠 묶음 둘에 들어 있습니다. 단지 ID: %', conflicting;
    END IF;

    SELECT string_agg(blocked.representative_id::text, ', ' ORDER BY blocked.representative_id)
    INTO conflicting
    FROM (
        SELECT member.representative_id
        FROM split_complex_members member
        JOIN housing_complexes complex ON complex.id = member.id
        GROUP BY member.representative_id
        HAVING bool_or(complex.admin_modified)
            OR count(DISTINCT (complex.provider, complex.pnu, complex.legal_dong_code, complex.province_code,
                               complex.city_county_district_code, complex.latitude, complex.longitude,
                               complex.completion_date, complex.heating_type, complex.housing_type,
                               complex.corridor_type, complex.elevator_installed, complex.parking_space_count,
                               complex.image_url, complex.recent_one_year_move_out_count))
                   FILTER (WHERE member.named = FALSE) > 1
            OR (SELECT count(*) FROM lh_household_target_decisions decision
                WHERE decision.housing_complex_id IN (
                    SELECT grouped.id FROM split_complex_members grouped
                    WHERE grouped.representative_id = member.representative_id)) > 1
    ) blocked;
    IF conflicting IS NOT NULL THEN
        RAISE EXCEPTION '같은 단지의 조각을 자동으로 합칠 수 없습니다. 대표 단지 ID: %', conflicting;
    END IF;
END $$;

-- 3. 되돌릴 때 쓸 합치기 전 상태: 묶음의 단지 행 전체와 그 주택형.
CREATE TEMPORARY TABLE split_complex_before ON COMMIT DROP AS
SELECT member.representative_id,
       sum(complex.total_household_count) AS total_household_count,
       jsonb_agg(to_jsonb(complex) || jsonb_build_object('housingTypes', COALESCE((
           SELECT jsonb_agg(to_jsonb(type) ORDER BY type.id)
           FROM housing_types type WHERE type.housing_complex_id = complex.id), '[]'::jsonb))
           ORDER BY complex.id) AS complexes
FROM split_complex_members member
JOIN housing_complexes complex ON complex.id = member.id
GROUP BY member.representative_id;

-- 4. 주택형은 이름·전용면적·공급면적 기준 합집합이다. 같은 주택형이 여러 조각에 있으면 한 행만 남긴다.
--    공급행이 가리키거나 관리자가 고친 행을 먼저, 다음으로 세대수가 가장 큰 조각(같으면 작은 단지 ID)의 행을 남긴다.
--    공급행이 가리키거나 관리자가 고친 행은 남는 행이 아니어도 지우지 않는다. 휴지통 주택형은 그대로 옮긴다.
CREATE TEMPORARY TABLE split_housing_types ON COMMIT DROP AS
SELECT candidate.id, candidate.protected,
       first_value(candidate.id) OVER (
           PARTITION BY candidate.representative_id, candidate.name, candidate.exclusive_area, candidate.supply_area
           ORDER BY candidate.protected DESC, candidate.complex_household_count DESC NULLS LAST,
                    candidate.housing_complex_id, candidate.id
       ) AS kept_id
FROM (
    SELECT type.id, type.name, type.exclusive_area, type.supply_area, type.housing_complex_id,
           member.representative_id, complex.total_household_count AS complex_household_count,
           (type.admin_modified OR type.name_admin_modified OR type.household_count_admin_modified
               OR EXISTS (SELECT 1 FROM supply_rows supply WHERE supply.housing_type_id = type.id)) AS protected
    FROM housing_types type
    JOIN split_complex_members member ON member.id = type.housing_complex_id
    JOIN housing_complexes complex ON complex.id = member.id
    WHERE type.admin_deleted = FALSE
) candidate;

DELETE FROM housing_types type
USING split_housing_types duplicate
WHERE type.id = duplicate.id AND duplicate.id <> duplicate.kept_id AND duplicate.protected = FALSE;

-- 5. 단지를 가리키는 기록을 대표로 옮긴다. 같은 사용자·같은 원천의 기록이 겹치면 하나만 남긴다.
DELETE FROM favorite_housing_complexes favorite
USING (
    SELECT favorite.id,
           row_number() OVER (PARTITION BY favorite.user_id, member.representative_id ORDER BY favorite.id) AS position
    FROM favorite_housing_complexes favorite
    JOIN split_complex_members member ON member.id = favorite.housing_complex_id
) ranked
WHERE ranked.id = favorite.id AND ranked.position > 1;

-- 알림 구독은 외래 키 없이 단지 ID를 글자로 가진다. 겹치면 켜져 있고 만료가 늦은 구독을 남긴다.
CREATE TEMPORARY TABLE split_subscriptions ON COMMIT DROP AS
SELECT subscription.id, subscription.user_id, subscription.target_id, member.representative_id,
       row_number() OVER (
           PARTITION BY subscription.user_id, member.representative_id
           ORDER BY subscription.active DESC, subscription.expires_at DESC, subscription.id
       ) AS position
FROM notification_subscriptions subscription
JOIN split_complex_members member
    ON subscription.target_type = 'COMPLEX' AND subscription.target_id = member.id::text;

-- 개인정보 고지 기록은 (사용자, 대상)으로 구독과 이어진다. 남길 구독의 고지를 남기고, 그런 고지가 없으면 가장 늦게 받은 고지를 남긴다.
-- 이 테이블은 개인정보 전용 마이그레이션(db/privacy)이 이 마이그레이션보다 뒤에 만들므로, 새 DB에는 아직 없고 옮길 고지도 없다.
DO $$
BEGIN
    IF to_regclass('public.privacy_notification_notices') IS NULL THEN
        RETURN;
    END IF;

    DELETE FROM privacy_notification_notices notice
    USING (
        SELECT notice.user_id, notice.target_id,
               row_number() OVER (
                   PARTITION BY notice.user_id, member.representative_id
                   ORDER BY (kept.id IS NOT NULL) DESC, notice.requested_at DESC, notice.target_id
               ) AS position
        FROM privacy_notification_notices notice
        JOIN split_complex_members member
            ON notice.target_type = 'COMPLEX' AND notice.target_id = member.id::text
        LEFT JOIN split_subscriptions kept
            ON kept.position = 1 AND kept.user_id = notice.user_id AND kept.target_id = notice.target_id
    ) ranked
    WHERE notice.target_type = 'COMPLEX' AND notice.user_id = ranked.user_id AND notice.target_id = ranked.target_id
      AND ranked.position > 1;

    UPDATE privacy_notification_notices notice
    SET target_id = member.representative_id::text
    FROM split_complex_members member
    WHERE notice.target_type = 'COMPLEX' AND notice.target_id = member.id::text
      AND member.id <> member.representative_id;
END $$;

DELETE FROM notification_subscriptions subscription
USING split_subscriptions ranked
WHERE ranked.id = subscription.id AND ranked.position > 1;

UPDATE notification_subscriptions subscription
SET target_id = member.representative_id::text
FROM split_complex_members member
WHERE subscription.target_type = 'COMPLEX' AND subscription.target_id = member.id::text
  AND member.id <> member.representative_id;

-- 비교 연결은 (단지, 분류, 원천 키)가 유니크라 대표에 같은 연결이 있으면 대표의 연결을 남긴다.
DELETE FROM complex_comparison_links link
USING (
    SELECT link.id,
           row_number() OVER (
               PARTITION BY member.representative_id, link.category, link.source_key
               ORDER BY (link.housing_complex_id = member.representative_id) DESC, link.id
           ) AS position
    FROM complex_comparison_links link
    JOIN split_complex_members member ON member.id = link.housing_complex_id
) ranked
WHERE ranked.id = link.id AND ranked.position > 1;

UPDATE housing_types moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE favorite_housing_complexes moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE announcement_application_schedules moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE announcement_complexes moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE agency_complexes moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE initial_registration_targets moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE housing_complex_reviews moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE complex_comparison_links moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE lh_household_complex_links moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE lh_household_target_decisions moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE myhome_complex_links moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

UPDATE housing_complex_aliases moved SET housing_complex_id = member.representative_id
FROM split_complex_members member
WHERE moved.housing_complex_id = member.id AND member.id <> member.representative_id;

-- 6. 대표 단지의 전체 세대수는 조각 세대수의 합이고, 금액 범위는 남은 주택형의 기본 임대조건에서 다시 구한다.
UPDATE housing_complexes complex
SET total_household_count = before.total_household_count,
    deposit_min = prices.deposit_min,
    deposit_max = prices.deposit_max,
    monthly_rent_min = prices.monthly_rent_min,
    monthly_rent_max = prices.monthly_rent_max,
    version = complex.version + 1
FROM split_complex_before before
LEFT JOIN LATERAL (
    SELECT min(type.basic_deposit) AS deposit_min, max(type.basic_deposit) AS deposit_max,
           min(type.basic_monthly_rent) AS monthly_rent_min, max(type.basic_monthly_rent) AS monthly_rent_max
    FROM housing_types type
    WHERE type.housing_complex_id = before.representative_id AND type.admin_deleted = FALSE
) prices ON TRUE
WHERE complex.id = before.representative_id;

-- 7. 합쳐진 단지 ID는 별칭으로 남겨 예전 주소가 대표 단지로 이어지게 하고, 단지 행은 지운다.
INSERT INTO housing_complex_aliases (id, housing_complex_id)
SELECT member.id, member.representative_id
FROM split_complex_members member
WHERE member.id <> member.representative_id;

DELETE FROM housing_complexes complex
USING split_complex_members member
WHERE complex.id = member.id AND member.id <> member.representative_id;

INSERT INTO admin_data_changes (resource_type, resource_id, action, actor, occurred_at, before_value, after_value)
SELECT 'COMPLEX', before.representative_id, 'MERGE_SPLIT_COMPLEXES', 'migration:V20261221_02', now(),
       jsonb_build_object('complexes', before.complexes)::text,
       (to_jsonb(complex) || jsonb_build_object('housingTypes', COALESCE((
           SELECT jsonb_agg(to_jsonb(type) ORDER BY type.id)
           FROM housing_types type WHERE type.housing_complex_id = complex.id), '[]'::jsonb)))::text
FROM split_complex_before before
JOIN housing_complexes complex ON complex.id = before.representative_id;

-- 8. 휴지통 밖 단지는 주소·공급유형·단지명이 같을 수 없다. 같은 주소·공급유형이라도 이름이 다른 단지(주거복지동 등)는 따로 둔다.
CREATE UNIQUE INDEX uk_housing_complexes_place_supply_name
    ON housing_complexes (replace(road_address, ' ', ''), supply_type, replace(name, ' ', ''))
    WHERE admin_deleted = FALSE;

-- 공고문의 '혼인 중이 아닐 것'은 '가족 형태 = 미혼'으로 저장되어, 이혼·사별 뒤 자녀를 혼자 키우는 회원(입력은 '한부모')이 '맞지 않음'으로
-- 판정됐다. PDF 추출 변환(ExtractedEligibility.FamilyTypes)은 이제 '미혼 또는 한부모'로 저장하므로, 이미 저장된 공개본과 초안도 같은 뜻으로 바꾼다.
-- 바꾸는 것: 공통 조건과 신청 경로 조건의 판정식(rule)에 있는 '미혼' 비교. 관리자가 직접 더한 조건(ID가 'manual-'로 시작)도 같다. 이 조건의
-- 이름(label)은 조건 문장이고 사용자 화면에 보이므로 함께 바꾼다. 추출한 조건의 이름은 공고 원문이라 둔다.
-- 두는 것: 한부모를 이미 함께 받는 묶음과 적용 조건(appliesWhen). 적용 조건을 넓히면 한부모에게 조건이 더 붙어 좁아진다.
-- 바뀐 행은 revision을 올려, 열어 둔 관리자 화면이 예전 조건으로 덮어쓰지 못하게 한다. updated_at은 관리자 화면이 '더 새로운 추출이 있는지'
-- 비교하는 저장 시각이라 두고, 다시 공개한 것이 아니므로 version과 published_at도 둔다.
-- 공개본이 바뀐 공고는 comparison_structure_changed 트리거가 회원 판정을 다시 계산하게 한다.
-- 이전 버전 앱도 바뀐 모양을 읽는다. 다만 배포가 끝나기 전이나 앱을 되돌린 동안 이전 버전이 공개한 공고는 여전히 '미혼'만 받으므로, 이전 앱이
-- 멈춘 뒤 남은 행이 있는지 확인한다. 데이터를 되돌리려면 배포 전 백업의 두 테이블 값을 쓴다.
CREATE FUNCTION pg_temp.accept_single_parent(rule JSONB) RETURNS JSONB LANGUAGE plpgsql IMMUTABLE AS $$
DECLARE
    unmarried CONSTANT JSONB := '{"operator": "EQUALS", "field": "FAMILY_TYPE", "expected": "UNMARRIED"}';
    -- 판정식은 쓰지 않는 칸까지 모두 적는다(ProfileRuleJsonModule).
    single_parent CONSTANT JSONB := '{"operator": "EQUALS", "field": "FAMILY_TYPE", "expected": "SINGLE_PARENT",
        "minimum": null, "maximum": null, "regions": [], "incomeLimit": null, "children": []}';
    any_of CONSTANT JSONB := '{"operator": "ANY", "field": null, "expected": null,
        "minimum": null, "maximum": null, "regions": [], "incomeLimit": null}';
    is_any CONSTANT BOOLEAN := rule->>'operator' = 'ANY';
    accepted JSONB;
BEGIN
    IF rule @> unmarried THEN
        RETURN any_of || jsonb_build_object('children', jsonb_build_array(rule, single_parent));
    END IF;
    -- 앱은 하위 조건 칸이 없거나 널이어도 빈 목록으로 읽는다. 여기서도 하위 조건이 없는 것으로 보고 그대로 둔다.
    IF jsonb_typeof(rule->'children') IS DISTINCT FROM 'array' OR rule->'children' = '[]' THEN
        RETURN rule;
    END IF;
    -- '하나 이상' 묶음에 바로 든 미혼은 따로 감싸지 않고, 그 묶음에 한부모가 없으면 끝에 더한다.
    SELECT jsonb_agg(CASE WHEN is_any AND child @> unmarried THEN child ELSE pg_temp.accept_single_parent(child) END
                     ORDER BY nth)
    INTO accepted
    FROM jsonb_array_elements(rule->'children') WITH ORDINALITY AS item(child, nth);
    IF is_any AND accepted @> jsonb_build_array(unmarried) AND NOT accepted @> jsonb_build_array(single_parent) THEN
        accepted := accepted || single_parent;
    END IF;
    RETURN jsonb_set(rule, '{children}', accepted);
END $$;

CREATE FUNCTION pg_temp.accept_single_parent_in_checks(checks JSONB) RETURNS JSONB LANGUAGE sql IMMUTABLE AS $$
    SELECT COALESCE(jsonb_agg(
        jsonb_set(entry, '{rule}', pg_temp.accept_single_parent(entry->'rule'))
            || CASE WHEN entry->>'id' LIKE 'manual-%' AND entry->>'label' = '가족 형태 미혼'
                    THEN '{"label": "가족 형태 미혼 또는 한부모"}' ELSE '{}' END::JSONB
        ORDER BY nth), '[]')
    FROM jsonb_array_elements(checks) WITH ORDINALITY AS item(entry, nth)
$$;

CREATE FUNCTION pg_temp.accept_single_parent_in_paths(paths JSONB) RETURNS JSONB LANGUAGE sql IMMUTABLE AS $$
    SELECT COALESCE(jsonb_agg(
        jsonb_set(path, '{checks}', pg_temp.accept_single_parent_in_checks(path->'checks')) ORDER BY nth), '[]')
    FROM jsonb_array_elements(paths) WITH ORDINALITY AS item(path, nth)
$$;

-- 공통 조건 칸이 생기기 전 내용에는 commonChecks가 없다. 없는 칸을 만들면 바꿀 것이 없는 행까지 갱신해 다시 판정하므로 있을 때만 바꾼다.
CREATE FUNCTION pg_temp.accept_single_parent_in_content(content JSONB) RETURNS JSONB LANGUAGE plpgsql IMMUTABLE AS $$
BEGIN
    IF jsonb_typeof(content->'commonChecks') = 'array' THEN
        content := jsonb_set(content, '{commonChecks}',
            pg_temp.accept_single_parent_in_checks(content->'commonChecks'));
    END IF;
    IF jsonb_typeof(content->'paths') = 'array' THEN
        content := jsonb_set(content, '{paths}', pg_temp.accept_single_parent_in_paths(content->'paths'));
    END IF;
    RETURN content;
END $$;

WITH changed AS (
    UPDATE basic_comparison_rule_sets
    SET content = pg_temp.accept_single_parent_in_content(content), revision = revision + 1
    WHERE content <> pg_temp.accept_single_parent_in_content(content)
    RETURNING id, content
)
UPDATE comparison_paths stored
SET checks = path->'checks'
FROM changed, LATERAL jsonb_array_elements(changed.content->'paths') path
WHERE stored.rule_set_id = changed.id AND stored.path_key = path->>'id';

DROP FUNCTION pg_temp.accept_single_parent_in_content(JSONB);
DROP FUNCTION pg_temp.accept_single_parent_in_paths(JSONB);
DROP FUNCTION pg_temp.accept_single_parent_in_checks(JSONB);
DROP FUNCTION pg_temp.accept_single_parent(JSONB);

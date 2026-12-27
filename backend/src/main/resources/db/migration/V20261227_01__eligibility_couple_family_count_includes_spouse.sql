-- 부부의 가족 수에 등본이 다른 배우자도 넣는다. 예전에는 등본에 함께 있는 가족만 세어, 배우자와 등본이 다른 부부는 두 사람의
-- 소득을 1인 가구 기준과 비교했다. 부부인데 1명이면 배우자를 빼고 센 답이므로 비우고 다시 묻는다. 배우자 등본에 자녀가 있을 수
-- 있어 2명으로 채우지 않는다. 2명 이상으로 답한 부부는 배우자를 넣었는지 알 수 없어 그대로 둔다.
-- version을 올리면 comparison_profile_changed 트리거가 그 회원만 다시 판정한다. updated_at은 회원이 저장한 시각이라 두고 바꾸지 않는다.
-- 이전 버전 앱은 배포가 끝나기 전까지 1명을 그대로 받아 1인 기준으로 판정한다. 새 앱은 그 답을 모르는 값으로 읽지만 저장된 판정은
-- 남으므로, 이전 앱이 멈춘 뒤 이 UPDATE를 한 번 더 실행한다. 1명인 부부만 고르므로 다시 실행해도 된다.
UPDATE basic_comparison_profiles
SET profile = jsonb_set(profile, '{facts,REGISTERED_FAMILY_COUNT}', '{"state": "UNKNOWN", "value": null}'),
    version = version + 1
WHERE profile @> '{"facts": {"FAMILY_TYPE": {"state": "PROVIDED", "value": "COUPLE_OR_ENGAGED"},
    "REGISTERED_FAMILY_COUNT": {"state": "PROVIDED", "value": 1}}}';

-- 공급정보와 접수처는 공고문 PDF에서만 가져온다. 기관 API가 준 값을 담던 곳을 지운다.
--   1. 기관 준비 줄(agency_supply_lines)을 지운다. 공고문으로 확정하기 전 공고는 공급정보를 보이지 않는다.
--   2. 확정 전 LH 공고에서 LH 상세가 준 접수처를 지운다. 관리자가 고친 공고와 확정한 공고의 접수처는 사람이나 공고문이 정한 값이라 둔다.
--   3. 원천 공급 지문, 공급 재확인 표시, LH 접수처 소유 표시 열을 지운다.

DROP TABLE agency_supply_lines;

DELETE FROM announcement_reception_places place
USING announcements a
WHERE a.id = place.announcement_id
  AND a.lh_reception_place_owned
  AND a.supply_confirmed_at IS NULL
  AND NOT a.admin_modified;

ALTER TABLE announcements
    DROP COLUMN lh_supply_fingerprint,
    DROP COLUMN supply_recheck_required,
    DROP COLUMN lh_reception_place_owned;

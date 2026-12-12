-- 공고 공급정보의 정본이 공고문 PDF 공급표가 되어 쓸모없어진 LH 공급 API(LH_ANNOUNCEMENT_SUPPLY) 수집의 저장 데이터를 지운다.
-- 읽거나 쓰는 코드는 같은 릴리스에서 지웠다.
--   - lh_announcement_supply_rows: LH 공급 API 응답 행이다. lh_announcement_query_sources를 참조한다.
--   - verified_lh_supply_replacements: 공급 감소 보류를 관리자가 승인한 기록이다. 보류·승인 기능을 지웠다.
--   - lh_announcement_supply_source: 2026-10-04 가져오기(V20261004_07)로 lh_announcement_query_sources로 옮긴 옛 원본이다.
--   - lh_announcement_query_sources의 공급 행과 그 조회 조건(lh_announcement_query_parameters), 공급 수집 대기·연결 행.
--   - 품질 비교에 근거로 연결한 LH 공급 원천(admin_comparison_sources): 원천 테이블과 함께 근거를 잃고, 남기면 비교 상세가 이 분류를 읽지 못한다.
-- 지난 수집·실패 기록(source_collection_records, external_data_collection_failures)이 원천 이름을 읽으므로
-- 열거 값(LH_ANNOUNCEMENT_SUPPLY)과 파이프라인 단계 값(COLLECT_LH_ANNOUNCEMENT_SUPPLIES)은 남긴다.
-- DROP TABLE이라 배포 사전 검사가 멈춘다. docs/operations/deployment.md '실행 중인 백엔드가 쓸 수 없는 마이그레이션' 절차로 반영한다.
-- 되돌릴 수 없으므로 반영 전 백업이 복구 경로다.

DROP TABLE lh_announcement_supply_rows;

DELETE FROM lh_announcement_query_parameters
WHERE source_id IN (SELECT id FROM lh_announcement_query_sources WHERE source = 'LH_ANNOUNCEMENT_SUPPLY');

DELETE FROM lh_announcement_query_sources WHERE source = 'LH_ANNOUNCEMENT_SUPPLY';

DELETE FROM pending_collection_targets WHERE source = 'LH_ANNOUNCEMENT_SUPPLY';

DELETE FROM lh_announcement_collection_links WHERE source = 'LH_ANNOUNCEMENT_SUPPLY';

DELETE FROM admin_comparison_sources WHERE category = 'LH_ANNOUNCEMENT_SUPPLY';

DROP TABLE verified_lh_supply_replacements;
DROP TABLE lh_announcement_supply_source;

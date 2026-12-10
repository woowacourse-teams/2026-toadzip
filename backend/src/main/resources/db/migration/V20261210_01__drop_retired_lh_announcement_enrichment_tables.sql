-- 지원을 종료한 LH 공고 보강의 실패 테이블과 옛 LH 임대 카탈로그 원본을 지운다. 읽거나 쓰는 코드는 같은 릴리스에서 지웠다.
--   - lh_announcement_enrichment_failures: LH 공고 상세·공급 보강 단계(ENRICH_LH_ANNOUNCEMENTS)를 종료한 뒤의 지난 실패다.
--   - lh_catalog_source: 2026-10-04 가져오기(V20261004_07)로 lh_lease_catalog_source_rows에 옮긴 옛 원본이다.
-- 지난 파이프라인 실행 기록이 단계 이름을 읽으므로 단계 값(ENRICH_LH_ANNOUNCEMENTS)은 남긴다.
-- DROP TABLE이라 배포 사전 검사가 멈춘다. docs/operations/deployment.md '실행 중인 백엔드가 쓸 수 없는 마이그레이션' 절차로 반영한다.
-- 되돌릴 수 없으므로 반영 전 백업이 복구 경로다.

DROP TABLE lh_announcement_enrichment_failures;
DROP TABLE lh_catalog_source;

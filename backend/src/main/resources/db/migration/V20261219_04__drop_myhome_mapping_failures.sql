-- 지원을 종료한 마이홈 단지·공고 정제가 남긴 실패 기록 테이블을 지운다. 정제 과정의 산출물이라 원천이 아니며, 마이홈 원천 테이블과
-- 단지 원천 연결(myhome_complex_links)은 출처로 남긴다. 실패 목록 조회와 공고 보정의 실패 해결 등 읽고 쓰는 코드는 같은 변경에서 지웠다.
-- DROP TABLE이라 배포 사전 검사가 멈춘다. docs/operations/deployment.md '실행 중인 백엔드가 쓸 수 없는 마이그레이션' 절차로 반영한다.
-- 되돌릴 수 없으므로 반영 전 백업이 복구 경로다.

DROP TABLE myhome_complex_mapping_failures;
DROP TABLE myhome_announcement_mapping_failures;

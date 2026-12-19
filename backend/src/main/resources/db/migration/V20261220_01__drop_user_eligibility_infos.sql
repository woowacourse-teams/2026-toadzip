-- 어떤 기능도 읽거나 쓰지 않던 사용자 신청자격 정보 테이블을 지운다. 신청자격 판정은 basic_comparison_profiles의 프로필을 쓰고,
-- 이 테이블을 매핑하던 엔티티는 같은 변경에서 지웠다. 소득·자산 같은 개인정보 칸만 남아 있어 보관할 이유가 없다.
-- DROP TABLE이라 배포 사전 검사가 멈춘다. docs/operations/deployment.md '실행 중인 백엔드가 쓸 수 없는 마이그레이션' 절차로 반영한다.
-- 되돌릴 수 없으므로 반영 전 백업이 복구 경로다.

DROP TABLE user_eligibility_infos;

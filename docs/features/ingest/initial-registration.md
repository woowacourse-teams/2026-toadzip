# 단지 등록 현황(지원 종료)

마이홈 원천으로 신규 단지를 찾아 최초 등록하던 기능은 지원을 종료했다. 단지·주택형은 관리자 직접 등록과 공고 PDF 보정으로만 만들고 바꾼다.

- `/api/admin/ingest/myhome/initial-registration` 아래 모든 요청(`GET`·`POST`, 하위 경로 포함)은 `410 INGEST_OPERATION_RETIRED`로 거절한다. 관리자 화면이 아직 이 경로를 부르므로 404 대신 종료 안내로 응답한다.
- 실행 유형 `complex-registration` 시작도 같은 410으로 거절하고 실행을 만들지 않는다. 지난 등록 실행 이력은 그대로 읽는다.
- 등록 대상·실패 테이블(`initial_registration_targets`·`initial_registration_failures`)과 기존 데이터는 지우지 않는다.

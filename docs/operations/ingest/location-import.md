# 단지 도로명주소 좌표 적재(지원 종료)

위치정보요약DB ZIP을 올려 마이홈 단지 주소의 좌표를 적재하던 기능은 지원을 종료했다. 새 단지의 주소·좌표는 관리자 단지 등록과 공고 PDF 보정의 주소 검색으로 정한다.

- `POST /api/admin/ingest/juso/location-summaries`는 `410 INGEST_OPERATION_RETIRED`로 거절하고 파일을 읽지 않는다.
- 이미 적재한 좌표 테이블(`road_address_locations`)과 데이터는 지우지 않는다.

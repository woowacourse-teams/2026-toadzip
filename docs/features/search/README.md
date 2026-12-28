# 검색·지도

공개 검색·지도 화면과 검색 API, 공식 지역 데이터 및 외부 지도·거리뷰 연동의 계약을 설명한다.

## 문서 안내

| 문서 | 다루는 내용 |
|---|---|
| [공개 지도·검색](map.md) | 사용자 탐색·위치 권한과 환경별 지도 설정 |
| [통합 검색](integrated-search.md) | 검색 유형·필터·정렬·응답 계약 |
| [위치 검색](location.md) | 지역·지하철역 검색 계약과 역 목록 갱신 |
| [지역 카탈로그](regions.md) | 공식 지역 코드·이름·정렬 기준 |
| [지역 경계](region-boundaries.md) | 경계 원본·가공·검증·배포와 표시 보정 한계 |
| [단지 평면도](floor-plans.md) | 평면도 원천·조회 API와 주택형에 잇는 규칙 |
| [단지 관리비](maintenance-fee.md) | 공용관리비와 개별사용료를 한 집의 금액으로 나누는 기준 |
| [월 부담 계산](monthly-cost.md) | 자금·금리로 집마다 한 달에 드는 돈을 계산하는 기준과 입력값 저장 |
| [거리뷰 서버 API](street-view-api.md) | 거리뷰 제공 정책·조회 계약과 미지원 처리 |
| [거리뷰 화면](street-view-ui.md) | SDK·브라우저 상태와 화면 상호작용·정리 |

## 관련 문서

지역 경계 변환 도구의 실행은 [오프라인 변환](../../../frontend/scripts/region-boundaries/README.md), 지도 상태·SDK 코드 배치는 [프론트 구조](../../development/frontend/architecture.md)를 따른다.

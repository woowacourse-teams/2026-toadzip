# bokduck-bot 저장소 규칙
<!-- 이 파일의 '## 고정 요약' 절만 매 리뷰 맨 앞에 실린다. 나머지는 리뷰어가 필요할 때 읽는다. 엔진은 base 브랜치의 이 파일만 읽는다. -->

## 고정 요약
- 목표 기준: PR 본문 '작업 목적'과 Closes #N 이슈. 목표 밖 지적은 인라인 대신 요약의 '범위 밖'에.
- ① 정확성: 경계·회귀·실패 경로, 테스트가 공개 경계에서 결과를 검증하는지(mock이 대상 동작을 대체하면 빠진 테스트).
- ② 단일 책임: 메서드 10줄·클래스 50줄은 '검토 신호'일 뿐. 지적은 서로 다른 변경 이유 두 개와 그 변경 비용을 적을 때만.
- ③ 아키텍처: docs/development/backend/architecture.md의 금지 규칙표·패키지 순서(admin→quality→ingest→announcement→location→housing→datachange·writeownership→global)·알려진 예외를 근거 줄과 함께. 과잉: 구현 하나짜리 인터페이스, 두 번째 사용처 없는 global, 전달만 하는 계층.
- 심각도: P1=데이터·권한·기존 API 파손 / P2=빠진 테스트, 구체적 비용이 있는 구조 / P3=선택 제안(diff hunk 안의 줄에만, 최대 3개).
- ai-worker(Python)도 백엔드와 같은 설계 기준.

## 경로별 근거 문서
| 경로 | 문서 |
|---|---|
| backend/** | backend/CODE_CONVENTION.md §3-5, docs/development/backend/architecture.md, docs/development/backend/persistence.md, docs/development/api.md |
| frontend/** | (추후) |
| ai-worker/** | 위 ②③ 기준 동일 |

## 자동 검사 현황
- 계층 경계 자동 테스트는 HousingRepositoryLayerBoundaryTest 한 곳뿐. 다른 기능의 의존 방향은 수동 확인 대상.

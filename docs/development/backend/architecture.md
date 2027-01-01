# 백엔드 아키텍처와 계층 경계

## 기본 형태

도메인별 패키지 안에 계층을 두는 레이어드 아키텍처를 사용한다.
패키지는 실제 코드가 필요할 때만 만들고 빈 계층을 미리 생성하지 않는다.

```text
com.toadzip.backend
├── housing
│   ├── controller
│   ├── service
│   ├── repository
│   ├── domain
│   ├── dto
│   ├── map          지도 묶음(CSV 정책·집계 저장소와 지도 진입점). 핵심 housing은 map을 참조하지 않는다
│   │   ├── controller
│   │   └── ...
│   ├── query
│   │   └── domain   조회 전용 타입(정렬·지도 범위·D-day). announcement.query.domain과 같은 자리
│   └── persistence  DB 변환기(AttributeConverter)
├── announcement
│   ├── controller   공고 자체(공고·수명주기·조회)는 기능 바로 아래 계층에 둔다
│   ├── domain
│   ├── schedule     자기 저장소·진입점이 있는 하위 기능은 하위 패키지 안에 계층을 둔다
│   │   ├── controller
│   │   └── ...
│   └── persistence  DB 변환기(AttributeConverter)
├── correction       공고를 공고문(PDF)으로 확정하는 과정
├── eligibility
├── interest
├── ingest
│   ├── lh          원천별 패키지 아래에 collection·refinement 같은 단계를 둔다
│   ├── myhome
│   └── pipeline
├── quality
└── global
```

## 의존 방향

```text
controller ──→ service ──→ repository ──→ domain
     │             └────────────────────→ domain
     └────────────→ dto ←─────────────── service
feature layers ─────────────────────────→ global
```

## 금지 규칙

| 출발점 | 금지 대상 |
|---|---|
| Controller | Repository 직접 호출 |
| Service | Controller |
| Repository | Controller, Service |
| Domain | Controller, Service, Repository, DTO, Web·JSON 기술 |
| DTO | 비즈니스 규칙, Repository |
| Global | 기능별 Domain과 비즈니스 규칙 |
| 모든 패키지 | 범용 `util` 패키지 |

Domain에는 JPA 매핑을 허용한다. Entity 응답 금지와 계층별 책임은
[CODE_CONVENTION.md](../../../backend/CODE_CONVENTION.md)를 원본으로 따른다.

## 기능 간 협력

- Controller는 소속 기능과 관계없이 Service를 호출할 수 있다.
- Service는 소속 기능과 관계없이 Repository를 호출할 수 있다.
- `HousingController → AnnouncementService`, `HousingService → AnnouncementRepository`를 허용한다.
- `AnnouncementController → HousingService`, `AnnouncementService → HousingRepository`도
  함께 구성할 수 있다.
- 기능 간 협력은 양방향일 수 있지만 각 객체의 의존은 Controller → Service → Repository
  방향을 유지한다.
- `HousingController ↔ AnnouncementService`처럼 객체가 서로를 참조하거나 의존 경로가
  순환해서는 안 된다.
- 공유 트랜잭션은 호출 Service가 범위와 실패 처리를 소유한다.
- 결합을 끊어야 할 실제 필요가 생기기 전에는 이벤트를 추가하지 않는다.

## 기능 패키지 의존 방향

공고·단지 데이터를 다루는 기능은 아래 순서에서 위쪽이 아래쪽만 참조한다.

```text
admin → quality → ingest → correction → announcement → location → housing → datachange · writeownership → global
```

| 패키지 | 맡는 일 |
|---|---|
| `admin` | 관리자 로그인 화면 계약, 보안 필터 체인, 운영 현황 |
| `quality` | 등록된 공고·단지를 수집 원천과 대조하고 검수하는 관리자 기능. LH 공고 수집 품질 조회(`ingest.lh.quality`)와는 다르다 |
| `ingest` | 원천 수집·정제. 원천별 패키지(`lh`, `gh`, `sh`, `myhome`) 아래에 단계를 둔다 |
| `correction` | 공고를 공고문(PDF)으로 확정하는 과정. PDF 추출(`extraction`), 보정 초안(`draft`), JSON·공급 보정(`apply`), PDF 자동 공개(`publication`), 자동 실행 스위치(`automation`) |
| `location` | 주소 조회와 좌표 변환 |
| `datachange` | 관리자 변경 이력, 변경 충돌 응답, 관리자 데이터 관리 API 표시 |
| `writeownership` | 수집·정제와 관리자 공고·단지 쓰기가 함께 쓰는 쓰기 소유권. PDF·공급정보 보정 적용은 쓰지 않고 공고·단지 행을 잠근다 |

- `announcement`는 `correction`을 참조하지 않는다. 공고에는 공고라는 사실(공고, 수명주기, 일정, 접수처, 공급표, 첨부, 공고 단지 연결, 조회)만 두고
  확정 과정의 판단은 `correction`에 둔다. 판단은 `correction`의 도메인 객체로 옮겨 가는 중이다. JSON 보정 한 건의 판단(문서 확인,
  기본정보 합치기, 일정·첨부 비교, 변경 없음, 공개)은 `correction.apply.domain`에 있고, 공급표 보정 규칙(`SupplySheetRules`)은
  저장소 조회와 떨어졌지만 공급표 보기 DTO를 다루므로 아직 서비스 패키지에 있다.
- `announcement`와 `housing`은 `ingest`를 참조하지 않는다. 수집 쪽 데이터가 필요하면 필요한 쪽이 인터페이스를
  정의하고 `ingest`가 구현한다.
- 등록값과 원천을 함께 봐야 하는 관리자 기능은 `quality`에 둔다.
- 다른 기능은 `admin`을 참조하지 않는다. 여러 기능이 쓰는 관리자 공용 타입은 `datachange`나 `global`에 두고,
  공고·단지 관리자 목록이 함께 쓰는 검색 조건과 요약은 `housing.dto`에 둔다.

알려진 예외는 다음과 같다.

- `housing`이 `announcement`를 참조하는 기존 코드(모집 상태 조회 등)가 남아 있다. 새로 늘리지 않는다.
- `eligibility`의 공고문 추출 신청자격 초안이 `correction.extraction`의 저장된 추출 결과를 읽는다. 신청자격 초안을 나눌 때 함께 정리한다.
- PDF 보정의 주택형 후보 조회(`correction.apply`)는 응답 오류 코드를 지키려고 `ingest.exception`의 `InvalidIngestRequestException`을 던진다.
- 단지 병합(`MyHomeComplexMergeStore`)은 단지 ID를 가진 테이블을 SQL로 직접 다시 가리킨다. `quality`의
  `complex_comparison_links`도 포함되므로 그 테이블을 바꿀 때 함께 본다.

## 패키지 기준

- `controller`, `service`, `repository`의 책임은 [CODE_CONVENTION.md](../../../backend/CODE_CONVENTION.md)를 따른다.
- `repository`의 데이터 접근 대상에는 DB와 외부 API가 포함된다.
- `domain`은 상태, 행위와 불변식을 소유한다.
- 계층 폴더의 파일이 많아지면 기능 안을 하위 기능으로 먼저 나누고 그 안에 계층을 둔다(`announcement.schedule.controller`). 하위 패키지는
  자기 저장소와 진입점이 있는 개념에만 만든다. 엔티티 안에서만 쓰는 부품(값 객체·enum)은 Java의 package-private이 하위 패키지에 통하지
  않으므로 엔티티와 같은 패키지에 두고 숨긴다.
- JPA `AttributeConverter`는 도메인 밖 기능의 `persistence` 패키지에 둔다.
- `dto`: 외부 계약과 계층 간 전달 데이터
- `global`: 설정, 공통 오류 처리 등 기능에 속하지 않는 기술 코드

## Global

- 공통 설정, 오류 처리와 안정된 기술 지원 코드만 둔다.
- 두 번째 실제 사용처가 생기기 전에는 기능 패키지에 둔다.
- 기능 이름이나 정책을 알아야 하는 코드는 `global`에 두지 않는다.
- 시간, ID와 외부 클라이언트는 소유 기능에 우선 배치한다.
- Controller는 로그인한 회원 번호를 `@LoginUser long userId`로 받고 `Authentication` 이름을 직접 숫자로 바꾸지 않는다. 비회원도 부르는 API는 `@LoginUser(required = false) Long userId`로 받아 비회원이면 `null`을 쓴다. 회원(`ROLE_USER`)이 아닌 로그인은 비회원으로 넘기지 않고 403 `FORBIDDEN`으로 거절한다.

## 구조 선택 기준

- 비즈니스 규칙은 Controller나 Repository가 아니라 Domain에 둔다.
- Controller는 역할이 아니라 리소스 경로 하나에 하나를 둔다. 같은 기본 경로를 여러 Controller가 나눠 갖지 않고, 하위 리소스(`/{id}/pdf-extractions` 등)는 별도 Controller로 둔다.
- Service는 유스케이스 흐름을 조율하고 상태·불변식 검사는 Domain에 맡긴다.
- 규칙을 옮겨 Entity가 커지면 관련 상태 묶음을 값 객체나 하위 객체로 떼고, 옮긴 규칙은 그 객체가 갖는다.
- 인터페이스는 대체 구현이나 테스트 경계가 실제로 필요할 때만 만든다.

## 변경 게이트

- 새 클래스의 책임과 소속 기능·계층을 한 문장으로 설명할 수 있다.
- 의존 방향과 트랜잭션 경계가 명확하다.
- 영향을 받는 기능과 데이터·API 호환성을 설명한다.
- 계층 검사가 없으면 구조 변경을 수동 검증으로 보고한다.

## 검증

- Controller가 Repository를 직접 참조하지 않는지 확인한다.
- Service와 Repository가 Controller에 의존하지 않는지 확인한다.
- Repository가 Service에 의존하지 않는지 확인한다.
- Domain이 상위 계층과 Web·JSON 기술에 의존하지 않는지 확인한다.
- 기능 간 의존도 계층 방향을 유지하고 객체 간 순환 의존이 없는지 확인한다.
- 자동 구조 검사가 없다면 실행하지 못한 검사와 수동 검토 결과를 보고한다.

# HTTP API와 오류 계약

## 경계 책임

```text
HTTP → Request DTO 검증 → Controller → Service → Domain / Repository → Response DTO
```

- Controller 책임과 Entity 응답 금지는 [CODE_CONVENTION.md](../../backend/CODE_CONVENTION.md)를 원본으로 따른다.
- 문법 검증은 Controller, 비즈니스 불변식은 Domain에서 처리한다.
- 날짜, 통화, 좌표와 식별자의 형식과 단위를 명시한다.
- 알 수 없는 입력을 조용히 보정하지 않고 일관된 오류로 거부한다.

## 요청과 응답

| 항목 | 규칙 |
|---|---|
| 경로 | 리소스 중심 명사, 소문자 kebab-case |
| JSON 필드 | lowerCamelCase |
| 날짜·시간 | ISO 8601, 시간대 또는 UTC 명시 |
| 목록 | 안정된 정렬, 커서 또는 페이지 계약 명시 |
| 부재 | `null`, 생략, 빈 값의 의미를 계약별로 고정 |

- 성공 상태는 생성, 조회, 변경, 삭제 결과에 맞게 선택한다.
- 비동기 처리는 접수와 완료를 구분한다.
- 원문 출처와 시각은 응답에서 의미가 섞이지 않게 분리한다.

## 패키지와 책임

```text
global/exception/
├── ErrorCode
├── BusinessException
├── ErrorResponse
└── GlobalExceptionAdvice
<feature>/exception/
├── <Feature>ErrorCode
├── <Feature>NotFoundException
└── Invalid<Feature>Exception
```

- `global.exception`: 기능과 무관한 공통 오류, 응답 모델과 오류 응답을 만드는 Advice
- `<feature>.exception`: 기능 예외와 그 예외의 HTTP 상태·`code`를 모은 `<Feature>ErrorCode` enum
- API 오류로 응답할 기능 예외는 `BusinessException`을 상속하고 자기 `<Feature>ErrorCode`를 넘긴다. 응답 `code`는 enum 상수 이름이다.
- 기능별 예외와 비즈니스 규칙을 `global.exception`에 모으지 않는다.

## 오류 응답

```json
{
  "code": "ANNOUNCEMENT_NOT_FOUND",
  "message": "모집 공고를 찾을 수 없습니다.",
  "traceId": "공개 가능한 추적 식별자"
}
```

```json
{
  "code": "VALIDATION_FAILED",
  "message": "요청값이 올바르지 않습니다.",
  "traceId": "abc123",
  "errors": [
    {"field": "applicationStartDate", "reason": "필수 값입니다."},
    {"field": "supplyRows[0].count", "reason": "100 이하여야 합니다."}
  ]
}
```

- `code`는 고정된 클라이언트 계약이고 같은 실패는 endpoint와 관계없이 같은 상태와 `code`로 응답한다.
- `message`와 `reason`에는 공개 가능한 문구만 쓰고 내부 예외명, SQL, 스택 트레이스와 비밀을 포함하지 않으며 `traceId`에도 공개 가능한 식별자만 사용한다.
- `errors`에는 가능한 모든 검증 실패를 담고 `field`는 요청 JSON의 필드명 또는 경로를 사용한다.

## 오류 상태와 Advice

| 오류 의미 | HTTP 상태 |
|---|---|
| 잘못된 요청 또는 도메인 값 | 400 |
| 리소스를 찾을 수 없음 | 404 |
| 지원하지 않는 HTTP 메서드 | 405 |
| 현재 상태와 요청이 충돌함 | 409 |
| 지원하지 않는 미디어 타입 | 415 |
| 예상하지 못한 서버 오류 | 500 |

- `GlobalExceptionAdvice` 하나가 `BusinessException`, DTO 검증, JSON 파싱, 지원하지 않는 메서드·미디어 타입과 미처리 예외를 응답으로 바꾼다. 기능별 Advice를 만들지 않는다.
- 응답 헤더나 필드 오류 목록이 필요한 예외는 `BusinessException`의 `headers()`·`errors()`를 재정의한다.
- 응답 본문 모양이 `ErrorResponse`와 다른 예외만 그 예외를 던지는 Controller 안의 `@ExceptionHandler`로 처리한다.
- 특정 Controller 클래스로 범위를 좁힌 Advice를 두지 않는다. 범위가 꼭 필요하면 어노테이션이나 패키지 기준으로 정하고, `Exception`까지 잡는 `GlobalExceptionAdvice`보다 앞서도록 순서를 명시한다.
- 예: `HousingController → AnnouncementService → AnnouncementNotFoundException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND) → GlobalExceptionAdvice`

## 예외 선택

- `IllegalArgumentException`을 400으로 바꾸는 Advice를 두지 않는다. 프로그래밍 오류와 내부 전제조건 위반을 사용자 입력 오류로 위장할 수 있다.
- 관리자 요청이 일으킬 수 있는 값 규칙 위반은 도메인이나 서비스가 `AdminDataInvalidException`(400 `INVALID_REQUEST`, 문구 그대로)으로 던진다. 요청 DTO 검증이 먼저 막는 값과 저장값 변환·설정·호출 규약 검사는 `IllegalArgumentException`으로 두어 500이 되게 한다.
- 예상 가능한 도메인 실패는 의미가 드러나는 기능별 예외로 정의한다.
- 요청이 일으킬 수 있는 상태 규칙 위반(지금 상태에서 할 수 없는 동작)은 도메인이 409 기능 예외로 던지고, 서비스는 같은 조건을 미리 물어 예외를 바꾸지 않는다. 그래야 검사를 빠뜨린 새 경로도 같은 응답을 받는다. `IllegalStateException`은 호출자가 지켜야 할 전제가 깨진 프로그래밍 오류에만 쓴다.
- 클라이언트가 실패 원인을 구분해야 하면 별도 예외 타입과 고정된 오류 `code`를 제공한다.
- 오류 상태, `code`와 검증 필드 계약은 Controller 테스트로 고정한다.

## 변경과 호환성

- 기존 필드의 의미·타입 변경과 필수화는 공개 계약 변경이다.
- 추가 필드는 클라이언트가 모르는 필드를 허용하는지 확인한다.
- breaking change는 승인과 마이그레이션 경로 없이 배포하지 않는다.
- 요청·응답 계약은 Controller 테스트로 고정한다.

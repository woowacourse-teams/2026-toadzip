# AI 워커

Postgres `ai_jobs` 작업 큐를 처리하는 Python 워커다. Spring은 작업을 넣고 결과를 읽으며, 관리자 취소와 마감 정리로만 진행 중 작업을 실패로 끝낸다. 꺼내기·lease·재시도·완료·실패와 PDF 비우기는 워커가 한다. 상태 전이 규칙과 Spring과 맞춘 JSON 형식은 [contract/README.md](contract/README.md)에 있다.

- `src/ai_worker/jobs.py`: `ai_jobs` SQL 전부. 연결은 autocommit이고 시각은 DB `now()`를 쓴다. 관리자 작업(`ADMIN`)을 서버 작업(`BATCH`)보다 먼저 꺼내고, 같은 PDF·입력·워커 버전으로 성공한 결과를 찾는다(`reusable_result`).
- `src/ai_worker/version.py`: 워커 버전. 패키지 소스 파일(프롬프트 포함)과 결과를 바꾸는 설정의 지문이라 손으로 올리지 않는다.
- `src/ai_worker/extraction.py`: 추출기 계약. 일시 오류(`TransientError`)는 시도가 남았으면 재시도하고, 그 밖의 오류는 바로 실패로 끝낸다.
- `src/ai_worker/worker.py`: `run_once`가 작업 하나를 꺼내 추출하고 기록한다. 처리하는 동안 1분마다 lease(3분)를 늘리고, 재시도 간격은 1분 → 5분, 넣은 지 40분이 지난 작업은 실패로 끝낸다. 한 번의 추출은 10분(`ATTEMPT_BUDGET`) 안에 끝나야 하고, 마감까지 그만큼 남지 않은 작업은 꺼내지 않는다. 같은 PDF·입력·버전으로 성공한 작업이 있으면 추출하지 않고 그 결과를 쓴다. `run`은 종료 신호까지 `run_once`를 되풀이하고, 오류가 나도 멈추지 않고 DB 연결이 끊기면 다시 연결한다.
- `src/ai_worker/announcement.py`: 공고문 PDF 추출기의 실행 흐름(`AnnouncementPdfExtractor.extract`). 아래 모듈을 차례로 부르고, `checks.py`가 쪽 번호를 원본 기준으로 바꾸고 검산 불일치를 경고로 남긴다. PDF 보정 저장은 공급표에 없는 주택형을 지우므로, `checks.missing_housing_types`가 PDF 수량표에 있는데(`supply_grouping.type_cells`) 결과 공급표에 없는 주택형과, 형명·전용면적이 같은 주택형이 결과에 없는 LH 주택형을 경고한다.
- `src/ai_worker/pages.py`: PDF를 열어 추출에 보낼 쪽을 고르고(`select`), 고른 쪽을 공급 단계·본문 단계 입력으로 나눈다(`prompt_pages`). 모집하는 집을 첨부 주택목록에만 적은 공고(LH 매입임대)인지도 여기서 정하고(`homes_in_attachment`), 그 공고의 표는 모두 본문·신청자격 단계로 보낸다.
- `src/ai_worker/tables.py`: 쪽의 표를 찾아 셀을 읽고, 공급표인지와 열 머리글의 역할(필드)을 판단한다(`page_tables`). 접수 일정표와, 주거급여 수급 여부로 나눈 상한 임대조건 표는 공급표로 보지 않고 본문 단계에만 보낸다. 앞 쪽 공급표의 열 역할을 머리글 없는 이어짐 표에 물려준다. 이어짐으로 본 표에 면적이 없고, 금액 없는 머리글로 시작하거나 앞 쪽이 공급표로 끝나지 않았으면 소득·자산 기준표일 수 있어, 불확실한 표로 두고 공급·본문·신청자격 단계에 모두 보낸다. 주택타입 열이 있으면 주택형(신청형) 행마다 세부 타입(`TableSubtype`)을 읽고, `supply_assembly.py`가 그 주택형의 주택타입(`houseTypes`)으로 쓴다. 공급대상 열을 `유형`·`공급 구분`으로만 적은 표(SH)는 그 열의 값이 모두 신청자 이름이고 신청자를 적은 다른 열이 없을 때만 대상 열로 읽는다. 주택형 대신 집마다 호수를 한 줄씩 적은 표(매입임대)는 호수를 주택형으로 읽는다(`unitNumber`).
- `src/ai_worker/supply_sources.py`: 공급표를 코드로 읽을지(`CodeSupply`) 모델로 읽을지(`ModelSupply`) 정한다. 코드 경로를 먼저 본다. `SupplyPlan`이 본문 단계 호출 전에 코드로 행을 묶어 두고, `start`가 Jev 확인 뒤 둘 중 하나를 돌려준다. 모집하는 집이 첨부 주택목록에만 있는 공고는 모델을 부르지 않고 빈 공급표를 낸다(`AttachmentSupply`). 셋은 같은 인터페이스(`wait`·`read`)로 같은 모양의 결과를 돌려준다. 코드 경로의 행 묶기(`supply_grouping.py`)와 Jev 확인(`jev.py`)은 이 안에서만 쓴다.
- `src/ai_worker/stage_prompts.py`: 단계별 프롬프트. 본문 단계 스키마를 그 단계 필드로 줄이고, LH 공고의 공급 단계에 LH 행을 번호 없는 참고 목록으로 붙인다. 표가 다른 제목 아래 나뉜 공고와 호수별 표가 있는 공고에만 그 표를 읽는 짧은 지시와 표 위 글을 덧붙인다.
- `src/ai_worker/supply_assembly.py`: 모델 답(`supply_answer.py`)과 코드가 읽은 표(`supply_grouping.py`)가 만든 칸 초안(`Draft`)을 공급표 모델과 단지로 조립하고(`assemble`), 값마다 그 칸이 있는 원문 표 행을 근거로 둔다. 원문 대조 검산(`source_check.py`)은 여기서 한 번만 한다. 신청자를 적은 열 없이 공급호수를 일반·우선으로만 나눈 표에서 모델이 그 둘을 공급대상으로 내면 두 열을 대상별 모집호수로 대조한다. 수량 칸이 없는 호수별 표는 집 한 줄을 모집 1호로 두고, 공고문이 적은 총 공급호수(`declared_total`)가 집 수와 같을 때만 확인된 모집수로 본다.
- `src/ai_worker/supply_sheet.py`: 공급표 모델(모집 단위 `Unit`·공급대상 `Entry`·함께 쓰는 수량 `Shared`와 그 미확인·근거). `merge.py`·`checks.py`·`source_frame.py`가 이 모델 위에서 신청 조건·검산·GH 식별자를 다루고, 마지막에 `emit`이 `data.supplySheet`로 내보낸다. 공급표 경고는 경로 대신 단지·주택형·공급대상 이름으로 알린다.
- `src/ai_worker/source_check.py`: 조립 중인 값을 같은 의미의 원문 표 칸과 대조하고(`check_source`), 확인하지 못한 값은 추출한 그대로 두고 미확인으로 남긴다. 가리킨 행이 여럿이면 단지·주택형·공급대상 이름이 같은 행과, 그 행의 칸이 세로로 병합된 행의 숫자로만 확인한다(`NamedRows`). 여러 칸이 함께 쓰는 수량도 같은 규칙을 따른다. 모집 칸을 함께 써 한 단위로 묶은 주택형들의 금액은 주택형마다 맞아야 확인된다. 원문 칸에 보증금·월임대료·모집수·전용면적이 있는데 추출 값이 비어 있으면(범위로 적은 칸, 모델이 빠뜨린 칸) 미확인으로 알린다. 공통 수량이나 예비자만 뽑는 표의 예비자 수가 대신하는 모집수는 알리지 않는다. 전환 뒤 총액일 수 있는 전환보증금과 예비자를 더한 모집수만 비운다. 확인한 수와 맞지 않는 모집수, 원문 대상 칸과 달라 다른 대상과 겹치는 이름은 `supply_assembly.py`가 비운다.
- `src/ai_worker/source_fill.py`: 모델이 비워 둔 보증금·월임대료·전환보증금 한도를 원문 표 칸에서 채운다(`fill_amounts`). 모델은 공급표만 옮기고 다른 쪽 임대조건표의 금액을 통째로 빠뜨리기도 한다. 단지·주택형·공급대상 이름이 맞는 줄들이 말하는 금액이 하나일 때만 채우고, 그 줄을 근거로 더해 `source_check.py`의 원문 대조를 똑같이 거친다. 금액이 여럿이거나, 범위로 적었거나, 단위를 알 수 없거나, 여러 신청자를 묶은 대상에 한 신청자의 줄만 있으면 비워 두고 미확인으로 알린다. 전환보증금은 열 머리글이 증액 한도일 때만 채운다. 전환한 뒤의 보증금 총액을 적은 열은 한도가 아니다.
- `src/ai_worker/source_coverage.py`: 원문 표에는 있는데 결과에 없는 모집 줄과 신청자 열을 찾아 쪽마다 경고 하나로 알린다(`unread_rows`). 단지의 주택형이나 공급대상을 모델이 통째로 빠뜨리면 대조할 값이 없어 `source_check.py`에는 걸리지 않는다. 소득 유무로 나눈 두 줄을 공급대상 하나로 합치거나 여러 신청자를 적은 줄에서 하나만 옮겨, 그 줄의 모집수나 보증금을 가진 대상이 없는 신청자도 알린다. 값은 채우지 않고, 이 경고가 있는 공고는 자동 공개를 보류한다.
- `src/ai_worker/merge.py`: 공급 단계와 본문 단계 결과를 합치고(`merge`) 단지 경로를 합친 순번으로 고친다. 단지 하나만 모집하는 공고에서 원문 표로 확인하지 못한 단지명이 하나뿐이면 비운다. 신청자격 조건을 공급표 대상의 신청 조건에 붙인다.
- `src/ai_worker/source_frame.py`: Spring이 넘긴 기관 공급 원천 행(`SourceFrame`)을 읽는다. LH 행은 공급행을 정하지 않는 참고 자료라 공급 단계 모델의 참고 목록과 `checks.py`의 같은 전용면적 모집수 검산에만 쓰고, GH 공급행 틀은 공급표 모집 단위와 지구명·주택형으로 맞춰 식별자를 채운다(`sourceRow`).
- `src/ai_worker/prompts/`: 추출 프롬프트·응답 스키마와 텍스트 입력용 앞뒤 문구. 모델·문구·쪽 입력을 바꾸면 대표 PDF로 정확도를 다시 확인한다.

스키마는 Spring Flyway가 관리한다. 워커는 `toadzip_ai_worker` 역할로 접속하고, 이 역할은 `ai_jobs`를 읽고 상태·결과 열만 고칠 수 있다.
역할은 [`infra/db/create-ai-worker-role.sql`](../infra/db/create-ai-worker-role.sql)로 만들고, 서버 배포는 [배포 운영의 AI 워커](../docs/operations/deployment.md#ai-워커)를 따른다.

## 실행

로컬 DB(`compose.local.yaml`)에 역할을 한 번 만든다.

```bash
docker compose -f compose.yaml -f compose.local.yaml exec -T db psql -U toadzip -d toadzip < infra/db/create-ai-worker-role.sql
docker compose -f compose.yaml -f compose.local.yaml exec db psql -U toadzip -d toadzip -c '\password toadzip_ai_worker'
```

공급표는 표 셀 구조로 코드가 묶고(`supply_grouping`), 수량 열의 뜻을 Jev로 확인한 경우에만 공급 단계 모델 호출을 생략한다(`jev`). `TYPESAFE_API_KEY`가 없거나 코드가 표 구조를 확신하지 못하면 공급표는 모델 단계로 처리한다.

컨테이너로 띄우려면 `.env`에 `AI_WORKER_DB_PASSWORD`·`ANTHROPIC_API_KEY`(선택 `TYPESAFE_API_KEY`)를 넣고 `docker compose -f compose.yaml -f compose.local.yaml --profile ai-worker up -d ai-worker`를 실행한다. 직접 띄울 때는 다음과 같다.

```bash
cd ai-worker
PGHOST=localhost PGPORT=5433 PGDATABASE=toadzip PGUSER=toadzip_ai_worker PGPASSWORD=<비밀번호> ANTHROPIC_API_KEY=<키> uv run python -m ai_worker
```

SIGTERM·SIGINT를 받으면 처리 중인 작업을 끝내고 멈춘다. 그 전에 강제로 끝나면 lease가 끝난 뒤 다른 워커가 그 작업을 다시 시도한다.

끝에 `--check`를 붙이면 작업을 꺼내지 않고 DB 접속과 `ai_jobs` 권한만 확인한 뒤 끝난다. 릴리스가 워커를 바꾸기 전에 이 확인을 실행한다.

## 테스트

Docker가 켜져 있어야 한다. 테스트는 Anthropic API를 부르지 않는다(`httpx.MockTransport`). 큐 테스트는 Postgres 17 컨테이너에 `ai_jobs` Flyway 마이그레이션(`conftest.MIGRATIONS`)을 그대로 적용하고, 워커를 제한 역할로 접속시켜 확인한다.

```bash
cd ai-worker
uv sync
uv run pytest
```

PR에서는 [AI Worker CI](../.github/workflows/ai-worker-ci.yml)가 같은 테스트를 돌린다.

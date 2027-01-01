# 개발·운영 배포

아래는 현재 저장소의 워크플로가 수행하는 동작이다. 서버의 비밀값·실제 실행 결과는 포함하지 않는다.
명령과 상대 경로는 각 서버의 저장소 루트를 기준으로 한다.

## 자동·수동 실행

| 환경 | 자동 실행 | 수동 실행 브랜치 | Runner 라벨 | 저장소 경로 변수 |
| --- | --- | --- | --- | --- |
| 개발 | `develop` 푸시 | `develop` | `toadzip-dev` | `DEV_DEPLOY_PATH` |
| 운영 | `main` 푸시 | `main` | `toadzip-prod` | `PROD_DEPLOY_PATH` |

[개발 배포](../../.github/workflows/deploy-dev.yml)와 [운영 배포](../../.github/workflows/deploy-prod.yml)는
[백엔드 CI](../../.github/workflows/backend-ci.yml)·[프론트 CI](../../.github/workflows/frontend-ci.yml)·[AI 워커 CI](../../.github/workflows/ai-worker-ci.yml)를 호출한다.
세 검사가 통과한 뒤 해당 서버의 Self-hosted Runner가 배포한다. PR 검사는 배포하지 않는다.
수동 실행도 위 브랜치 조건을 적용한다.

서버의 Runner는 Git 저장소와 Docker를 실행할 수 있어야 한다. GitHub의 Actions 저장소 변수에
실제 프로젝트 절대 경로를 등록한다. Runner 설치 폴더가 아니라 `.git`·Compose 파일이 있는 경로다.
경로가 틀리면 Git 명령부터 실패한다. 변수나 로그에 실제 인증정보를 넣지 않는다.

## CI 실행 범위

- PR은 `dorny/paths-filter`로 변경된 영역만 검증한다. 설명 문서만 바뀌면 무거운 검증을 생략한다.
  루트 설정, `.github/`, `scripts/`, `tests/`의 실행 파일과 문서용 예시 입력 `docs/fixtures/` 변경은 양쪽 검증을 실행한다.
  백엔드의 지도 대표 좌표 CSV도 프론트엔드 일치 검사에서 읽으므로 양쪽을 검증한다.
  [ci-paths.yml](../../.github/ci-paths.yml)의 제외 규칙은 `some-with-excludes` 방식으로 평가한다. 소스 디렉터리 안의 Markdown 리소스는 제외하지 않는다.
- [백엔드 CI](../../.github/workflows/backend-ci.yml)는 Flyway 검사와 백엔드 테스트 두 분할을 실행하고 `Backend Check`로 결과를 모은다.
  [프론트 CI](../../.github/workflows/frontend-ci.yml)는 린트·테스트·빌드와 알림 배포 설정을 `Frontend Check`로 검사한다.
  경로 감지가 실패하거나 필요한 테스트가 실패·취소되면 통과하지 않는다.
  백엔드는 두 분할이 모두 성공해야 통과하며, 변경이 없어서 분할을 생략한 경우만 성공으로 처리한다.
- `develop`·`main` 배포에서 재사용 워크플로를 호출하면 경로 필터 없이 전체를 검증한다.
  호출하는 워크플로에도 `contents: read`, `pull-requests: read` 권한이 필요하다.
- Gradle 캐시는 PR에서 읽기 전용이며, `develop`·`main`의 `application` 분할만 저장한다. 두 분할 모두 전체 소스를 컴파일한다.
  `Set up Gradle` 로그의 복원 결과와 `compileJava`·`compileTestJava`의 `FROM-CACHE`를 확인한다. `test --rerun`으로 테스트는 매번 실행한다.
- 백엔드 보고서는 `backend-test-reports-ingest`와 `backend-test-reports-application` 아티팩트에 각각 저장된다.
  로컬 분할 실행 방법은 [백엔드 테스트 전략](../development/backend/testing.md#실행-순서)을 따른다.

## Blue/Green 서버 준비

Runner에는 Git·Bash·`flock`·Python 3·Docker Compose가 필요하다. 서버별 `.env`는 기존대로 보존하며
개발은 `SPRING_PROFILES_ACTIVE=dev`, 운영은 `prod`를 사용한다. 해석된 Compose 환경값을 로그에 출력하지 않는다.

| 저장소 변수 | 용도 |
| --- | --- |
| `DEV_DEPLOY_PATH` / `PROD_DEPLOY_PATH` | 기존 서버 체크아웃의 절대 경로 |
| `DEV_BLUEGREEN_URL` / `PROD_BLUEGREEN_URL` | 실제 Edge/Caddy를 거치는 공개 HTTPS 주소. 미설정이면 배포 중단 |
| `DEV_BLUEGREEN_RUNTIME` / `PROD_BLUEGREEN_RUNTIME` | 선택 설정. 기본은 체크아웃의 `infra/runtime/bluegreen` |
| `DEV_BLUEGREEN_COMPOSE_OVERRIDES` / `PROD_BLUEGREEN_COMPOSE_OVERRIDES` | 선택 설정. 기본 Caddy·인증파일 설정 외에 추가할 Compose 파일 경로를 한 줄에 하나씩 지정 |

`python3 -B scripts/prepare-bluegreen.py`로 `infra/runtime/bluegreen/`을 준비하고
설정 마운트·정적 파일 보관 경로·실제 진입점 전환을 먼저 완료한다.
배포 상태는 Git에서 제외하며, 설정 원본은 `infra/nginx/edge/default.conf`로 관리한다.
[Linux 배포 도구](../../scripts/README.md#linux-프론트백엔드-bluegreen-도구)의 초기 준비를 따른다.
워크플로는 최초 컨테이너·TLS·Caddy·모니터링·DB를 생성하거나 공개 포트를 변경하지 않는다.
기존 프론트 컨테이너가 진입점인 서버에서는 [Caddy 설정과 포트 전환](caddy-ingress.md)을 먼저 적용한다.

API와 메트릭 upstream이 같은 색상이어야 하며 서버 overlay가 요구하는 Edge 관리 포트가 없거나 다른 주소에
연결돼 있으면 배포를 중단한다. 메트릭 경로와 접근 제한은 [모니터링 설정](monitoring.md#bluegreen-메트릭-수집)을 따른다.

기존 `.env`의 `COMPOSE_FILE`은 이 명령에서 자동 적용하지 않는다. Actions는 `compose.yaml`·`compose.bluegreen.yaml`에
`compose.caddy-server.yaml`·`compose.notification-credentials.yaml`을 명시적으로 추가한다.
서버에는 [Firebase 인증파일 경로와 읽기 권한](notifications.md#설정과-출시-순서)이 준비되어 있어야 한다.
위 저장소 변수는 그 외 서버별 추가 설정에 사용하며, 기본 두 파일은 중복 등록하지 않아도 된다.
이전 경로를 `*_BLUEGREEN_RUNTIME`이나 서버 `EDGE_NGINX_*`에 지정했다면 새 경로로 함께 변경한다. ADC 등 런타임 설정을 legacy `backend`에만 덧붙이는 overlay는
두 색상에도 같은 필수 환경·마운트를 전달해야 한다. 누락·환경 프로필 불일치·후보 호스트 포트 공개는 사전 검사에서 거부한다.
서버 인증정보는 GitHub 저장소 변수에 넣지 않고 기존 서버 파일·자격 관리 방식을 유지한다.

## 서버에서 실행하는 작업

개발·운영 모두 다음 순서로 실행한다.

1. 공개 HTTPS 주소와 기존 런타임 경로를 확인하고, 수동 배포와 공유하는 `deploy.lock`을 잡는다.
2. 로컬 변경이 없는지 확인한다. `git fetch` 후 CI 실행의 `GITHUB_SHA`가 대상 브랜치의 이력에 속하는지 확인하고
   해당 커밋으로 detached checkout한다. 최신 브랜치 커밋으로 대체하지 않는다. 기존 서버 환경 파일·개인 자료는 삭제하지 않는다.
3. [`release-bluegreen.py`](../../scripts/release-bluegreen.py)가 체크아웃 SHA·깨끗한 작업 트리·환경 프로필·필수 런타임 설정을 확인한다.
   두 서비스의 현재 경로·응답과 Edge 정적 파일 제공까지 확인한 뒤 빌드한다.
   빌드 전에 `org.opencontainers.image.revision` 라벨이 붙었지만 어느 컨테이너(정지 포함)도 쓰지 않는 이미지와 24시간 쓰이지 않은 빌드 캐시를 지운다.
   실행 중인 색과 롤백용으로 보관된 반대 색 컨테이너의 이미지는 남는다. 배포마다 이미지 세 개(워커만 약 1.1GB)가 쌓여 디스크가 차는 것을 막는다.
4. `toadzip-backend:<SHA>`, `toadzip-frontend:<SHA>`, `toadzip-ai-worker:<SHA>`를 순차 빌드한다. 기존 Compose 빌드 인자와 Dockerfile을 사용하고
   이미지에 `org.opencontainers.image.revision`을 기록한다. 세 이미지의 빌드·라벨 검증이 모두 끝나야 배포한다.
5. 고정된 이미지 ID로 백엔드 → 프론트 → AI 워커 순서로 배포한다. 백엔드·프론트는 후보 기동·전환·요청 종료 대기·이전 컨테이너 정지를 실행하고,
   AI 워커는 트래픽을 받지 않아 마지막에 새 이미지로 다시 띄운다. 워커 배포가 실패해도 백엔드·프론트는 같은 새 버전으로 남는다(아래 [AI 워커](#ai-워커)).
   Git 갱신부터 빌드·세 서비스 배포까지 같은 잠금을 유지한다.
6. 성공·실패 단계, 완료한 서비스, 빌드 이미지 ID와 런타임 설정의 연결 색상을 Actions 로그·Step Summary 및
   런타임 `releases/<SHA>-<임의 ID>.json`에 남긴다. 실제 수신 경로가 확인되지 못한 실패에서는 로그·설정 백업도 함께 점검한다.

워크플로가 내부에서 실행하는 명령은 다음과 같다. `--lock-fd 9`는 준비 단계부터 부모 셸이 보유한 잠금이며,
일반 수동 실행에서는 이 옵션을 생략하면 도구가 같은 잠금을 직접 획득한다.

```shell
python3 -B scripts/release-bluegreen.py \
  --revision "$CI_COMMIT" --environment dev \
  --runtime "$runtime" --url "$BLUEGREEN_URL" --lock-fd 9 \
  --compose-override compose.caddy-server.yaml \
  --compose-override compose.notification-credentials.yaml
```

- 환경별 Actions concurrency를 유지하고 진행 중인 배포를 취소하지 않는다. 배포 job 제한은 기존 30분이다.
- 서버에서 이미지를 빌드하며 GHCR은 사용하지 않는다. 빌드는 서비스별로 순차 수행한다.
- 기존 `.env`·인증서·볼륨을 유지한다. Git 작업 트리가 수정되었으면 강제 reset·clean 없이 중단한다.
- 프론트 빌드 실패는 백엔드 전환 전에 중단한다. 백엔드 배포 실패는 프론트 배포를 실행하지 않는다.
- 백엔드 전환 후 프론트 배포가 실패하면 **백엔드는 새 버전으로 남을 수 있다.** 서비스별 경로 복구와
  전체 릴리스의 원복을 구분한다. 보고된 실제 상태와 백업·DB 호환성을 확인한 뒤 필요한 서비스만 원복한다.
- 요청 경로 복구는 이미 성공한 Flyway 마이그레이션을 취소하지 않는다. 아래 특별 배포 절차는 별도로 적용한다.

CI에서 실행하는 빠른 배포 검사는 `tests/deployment/test_bluegreen.py`와 `test_release_bluegreen.py`다.
실제 Linux 빌드·전환을 시험하는 격리 검증은 [검증 안내](../../tests/README.md#linux-릴리스-통합-검증)를 따른다.
코드 변경·로컬 시험 성공은 실제 Actions 실행 또는 개발·운영 서버 적용 완료를 뜻하지 않는다.

## AI 워커

[AI 워커](../../ai-worker/README.md)는 Postgres `ai_jobs` 큐에서 공고문 PDF 추출 작업을 꺼내 처리한다. Compose 서비스 `ai-worker`는
`ai-worker` 프로필에 있어 일반 `docker compose up`으로는 뜨지 않고, 릴리스 도구가 서비스 이름을 지정해 빌드·기동한다.

서버마다 처음 한 번 준비한다. 워커 설정이 비어 있으면 릴리스는 사전 검사에서 빌드 전에 멈춘다.

1. 주 DB(`toadzip`, `PRIMARY_DB_NAME`이 다르면 스크립트의 `GRANT CONNECT ON DATABASE` 이름도 바꾼다)에 관리자 계정으로 접속해 [`infra/db/create-ai-worker-role.sql`](../../infra/db/create-ai-worker-role.sql)을 실행하고
   `\password toadzip_ai_worker`로 비밀번호를 정한다. 역할은 `ai_jobs`를 읽고 상태·결과 열만 고칠 수 있다.
   `ai_jobs` 마이그레이션이 이미 적용된 DB에도 같은 권한을 준다.
2. 서버 `.env`에 `AI_WORKER_DB_PASSWORD`(위 비밀번호)와 `ANTHROPIC_API_KEY`를 넣는다. 접속 주소는 백엔드와 같은 `PRIMARY_DB_*`를 쓴다.
3. 릴리스는 실행 중인 워커를 바꾸기 전에 새 이미지로 `run --rm ai-worker --check`를 실행해 DB 접속과 `ai_jobs` 읽기·상태 열 수정 권한을 확인한다.
   비밀번호·역할·권한·네트워크 문제로 확인에 실패하면 `deploy-ai-worker` 단계에서 멈추고, 실행 중인 워커는 이전 이미지로 그대로 둔다. 오류 문구 끝에 워커가 남긴 이유가 붙는다.
   확인을 지나면 워커를 새 이미지로 다시 띄운다. 이미지의 healthcheck는 워커가 DB에서 작업 꺼내기에 성공하며 큐를 처리하는 동안만 healthy여서, 그 뒤에 접속을 잃어도 같은 단계에서 실패한다.
   그때는 릴리스와 같은 Compose 파일·프로젝트로 `logs ai-worker`를 열어 DB 연결·권한 오류를 확인한다. 어느 쪽이든 백엔드·프론트는 이미 새 버전이다.

- 종료 신호를 받으면 처리 중인 추출을 끝내고 멈춘다. `stop_grace_period`는 2분이며, 그 뒤 강제 종료된 작업은 lease(3분)가 끝나면 다음 시도로 다시 처리된다.
  그래서 배포 중 추출 한 건이 유료 호출을 한 번 더 할 수 있다.
- 넣은 지 마감이 지난 `PENDING`·`RUNNING`·`RETRY` 작업은 워커만 `FAILED`로 끝낸다. 그래서 워커가 멈춘 동안에는 그 공고의 새 추출 요청이
  진행 중 작업 때문에 409로 거절되고, 작업 행의 PDF도 워커가 다시 돌 때까지 지워지지 않는다.
- 롤백 워크플로는 백엔드·프론트만 되돌리고 워커는 그대로 둔다. 되돌린 백엔드가 `ai_jobs` 계약과 맞는지 확인한다.
- 워커는 결과와 함께 `ai_jobs.worker_version`을 쓰므로 이 열을 만드는 백엔드 마이그레이션(`V20261117_03`)이 먼저 적용돼야 `--check`를 지난다. 릴리스의 배포 순서(백엔드 → 워커)가 이를 지킨다. 그 마이그레이션은 워커 역할이 있으면 열 권한도 준다.
- 워커 이미지는 PyMuPDF 의존성(onnxruntime 등)으로 약 1.1GB다.

## 직전 배포 롤백

[Rollback Blue/Green](../../.github/workflows/rollback.yml)은 수동 실행 전용이다.
[GitHub 수동 실행 조건](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow)에 따라
워크플로 파일이 저장소 기본 브랜치에 등록되어 있어야 Actions에서 실행할 수 있다.
개발은 `develop` 브랜치·`dev`, 운영은 `main` 브랜치·`prod` 조합만 허용한다.
자동 배포와 같은 Actions concurrency 그룹 및 서버 `deploy.lock`을 사용한다.
기존 수동 배포 명령은 그대로 사용하며, 아래 롤백은 이미 보관된 컨테이너를 복원하는 별도 명령이다.

1. 직전 성공한 배포의 전체 커밋 SHA를 Actions 로그·Summary 또는 서버 `releases/*.json`에서 확인한다.
   그 버전의 백엔드가 현재 DB 스키마와 호환되는지 먼저 확인한다. 롤백은 DB 변경을 되돌리지 않는다.
2. Actions에서 **Rollback Blue/Green → Run workflow**를 선택하고 환경에 맞는 브랜치와
   `environment`, `target_revision`을 지정한다. `target_revision`은 40자리 전체 SHA다.
3. 워크플로는 양쪽 서비스의 반대 색상에 보관된 이미지가 모두 지정 SHA인지 확인하고 healthy를 확인한다.
   백엔드는 컨테이너 안에서 공고 목록 조회도 성공해야 하므로 현재 스키마를 쓸 수 없는 버전으로는 전환하지 않는다.
   대상이 없거나 다른 커밋이면 트래픽 전환 전에 중단한다. 초기 legacy → Blue 전환 직후에는
   반대 Green 컨테이너가 없으므로 이 기능으로 legacy 컨테이너를 복구할 수 없다.
4. 준비된 두 대상의 upstream을 한 설정으로 함께 전환하고 실제 요청 경로·health·공고 조회와 기존 요청 종료를 확인한다.
   현재 앱이 종료되어도 보관된 대상을 준비해 복구할 수 있다. 이전 이미지를 다시 빌드하거나 컨테이너를 재생성하지 않으며,
   대상 앱의 Flyway 실행 여부는 해당 버전의 시작 동작을 따른다.
5. 실행 Summary의 `success`, 두 완료 항목, 전환 전후 커밋·이미지 ID와 시작·완료 UTC 시각·소요 시간을 확인한다.
   배포 전부터 외부 요청 관찰을 켜 두고 롤백 완료 후까지 응답 실패 여부를 함께 확인한다.
   실행 링크와 관찰 결과를 이슈·PR에 첨부하면 롤백 검증 기록으로 사용할 수 있다.

같은 커밋이 이미 활성화되어 있으면 중단한다. 같은 버전을 다른 색상으로 재배포하는 시험은
서로 다른 버전 간 복구 증거가 되지 않는다. 다음 배포가 보관 대상을 재생성하면 그보다 오래된
버전으로는 이 도구만으로 돌아갈 수 없다.

기록은 Actions 로그·Summary와 서버 `infra/runtime/bluegreen/rollbacks/*.json`에 남긴다.
시작·완료 시각은 잠금을 획득한 뒤 실제 롤백 도구를 실행한 시간이며 Actions 대기·Git 준비 시간은 제외한다.
일반 실패·인터럽트에도 실패 단계와 현재 설정 경로를 기록한다. 강제 종료·호스트 장애에서는 완료 기록이 없을 수 있다.
전환 검증에 실패하면 이전 설정으로 복구를 시도하지만 기존 앱 자체가 장애이면 복구 검증도 실패할 수 있다.
이전 컨테이너 정리 단계에서 실패하면 전환된 경로를 유지하고 실패로 보고한다.
실패 시 `completed`·`stage`·`routes`와 백업을 보고 실제 상태를 확인하며 전체 복구 성공으로 해석하지 않는다.

SSH에서 직접 수행해야 할 때는 저장소 루트에서 다음을 실행한다. `--lock-fd`를 생략하면 같은 잠금을 직접 잡는다.
실행 결과는 서버에 저장되지만 Actions에는 남지 않는다.

```shell
python3 -B scripts/rollback-bluegreen.py \
  --target-revision <직전_성공_배포의_40자리_SHA> \
  --environment dev --url https://dev.bokduckbang.com \
  --compose-override compose.caddy-server.yaml \
  --compose-override compose.notification-credentials.yaml
```

## DB 전환·계약 변경이 필요한 특별 배포

현재 워크플로는 호스트의 개인정보·알림 스키마 점검 스크립트와 writer의 단계별 중지를 실행하지 않는다.
앱 내부의 시작 검사·Flyway·healthcheck와 별도 승인·백업·복제본 검증·사후 점검은 다른 절차다.

기존 DB의 최초 Flyway·개인정보 전환이나 구버전과 혼용할 수 없는 릴리스는 다음을 적용한다.

1. develop·main 병합이 자동 배포를 시작한다는 점을 먼저 확인한다. 승인된 정비 작업에서는
   해당 자동 배포를 중지하고 진행 중인 배포가 없는지 확인한다. 저장소 밖 자동화도 함께 확인한다.
2. 대상 DB·백업·격리 복제본과 완성 릴리스를 준비한다. 기존 DB 도입은
   [Flyway 절차](database/flyway.md), 개인정보 전환은 [개인정보 배포](database/privacy-deployment.md)를 따른다.
3. 해당 문서의 중지·검사·기동·사후 확인을 승인된 운영자가 수행한다.
   일반 Blue/Green 배포로 특별 배포를 대신하지 않는다.
4. 스키마·서비스·로그인 등 해당 기능 확인을 마친 뒤 자동 배포를 재개한다.

신청자격 저장 구조 전환은 [신청자격 DB 전환](database/eligibility-upgrade.md)의 writer 중단·투영 검증·재판정 기동 순서를 따른다.
알림 스키마의 별도 읽기 전용 점검은 [알림 운영](notifications.md)을 따른다.
운영 DB에 대한 실행·복구 승인은 문서 수정이나 CI 성공으로 대신하지 않는다.

### 실행 중인 백엔드가 쓸 수 없는 마이그레이션

두 색상은 같은 DB를 쓰고 후보가 기동하면서 Flyway를 먼저 적용한다. 새 마이그레이션이 이전 버전이 매핑한
열·테이블을 지우거나 바꾸면 전환 전부터 이전 백엔드가 요청에 실패한다. 전환 직전 검사가 이전 경로를 다시 확인하므로
배포는 멈추고, 재실행·롤백도 같은 이유로 복구하지 못한다. 롤백은 DB를 되돌리지 않는다.

- 릴리스는 빌드 전 사전 검사에서 실행 중인 백엔드 이미지의 `org.opencontainers.image.revision`과 배포할 커밋을 비교한다.
  `bluegreen.py` 단독 배포는 후보를 기동하기 전에 후보 이미지의 같은 라벨과 비교한다. 그 사이에 추가·수정된 `backend/src/main/resources/db/migration/*.sql`에서 주석을 뺀 본문에 `DROP TABLE`,
  `ALTER TABLE … DROP`(제약·기본값·NOT NULL 해제는 제외), `ALTER TABLE … RENAME`(제약 이름 변경 제외),
  `ALTER COLUMN … TYPE`, `SET NOT NULL`이 있으면 `Candidate migrations break the active backend`로 멈춘다.
  빌드·DB 변경·세 서비스 배포 모두 하지 않는다. `bluegreen.py` 단독 배포에서 두 이미지가 같으면 비교하지 않는다.
  라벨이 없거나 실행 중인 리비전이 서버 체크아웃 이력에 없으면 `Cannot compare candidate migrations`로 멈춘다.
- 이 검사는 문장 형태만 본다. 이전 버전이 쓰지 않는 열을 지우는 정리 단계도 멈추고, 목록에 없는 비호환(예: 이전 버전이
  쓰는 값을 막는 새 CHECK 제약)은 통과시킨다. 통과한 비호환은 지금처럼 전환 직전 검사에서 멈추므로 릴리스마다 공존 가능성을 따로 확인한다.
- 멈춘 릴리스는 아래 절차를 마친 뒤 **Deploy Dev/Prod → Run workflow**에서 `allow_incompatible_schema`를 켜고 같은 커밋을 다시 실행한다.
  SSH에서는 `release-bluegreen.py`·`bluegreen.py`에 `--allow-incompatible-schema`를 붙인다. push로 시작한 실행은 항상 이 값이 꺼져 있다.
- 허용 실행은 이전 경로의 공고 조회 실패를 원인과 관계없이 경고로 넘긴다. Edge·health·이전 컨테이너 도달은 그대로 확인한다.
  전환이 실패해 이전 경로로 되돌렸는데 그 백엔드도 조회에 실패하면 오류에 `its announcement query still fails`를 붙인다.
  후보는 전환 전에 컨테이너 안에서 공고 목록 조회까지 성공해야 하며(일반 배포·롤백도 같다), 실패하면 경로를 바꾸지 않는다.
  전환 뒤 검사는 허용 여부와 관계없이 엄격하다. 이미 이전 버전이 깨진 개발 서버도 같은 허용 실행으로 새 버전에 전환해 복구한다.

운영 순서는 다음과 같다. 운영 DB 실행은 승인된 운영자만 한다.

1. 릴리스 PR을 병합하기 전에 정비 시간을 정한다. 병합으로 시작한 자동 배포는 위 검사에서 멈추는 것이 정상이며,
   실패 단계가 `preflight`이고 오류에 `Candidate migrations break the active backend`가 있는지, 경로가 그대로인지 확인한다.
2. 운영 서버에서 주 DB 전체를 `pg_dump -Fc`로 백업한다. 그 백업을 네트워크 없는 격리 PostgreSQL에 복원하고
   새 백엔드 이미지를 연결해 미적용 마이그레이션 전체와 기동·공고 조회가 성공하는지 확인한다(복원 명령은 [Flyway 절차](database/flyway.md)).
   운영 데이터에서만 실패하는 `SET NOT NULL`·데이터 이동을 여기서 찾는다. 실패하면 운영 반영을 하지 않고 마이그레이션을 고친다.
3. 정비 직전에 진행 중인 관리자 수집·PDF 보정이 없는지 확인하고, `ai_jobs`에 `PENDING`·`RUNNING`·`RETRY`가 없을 때
   AI 워커를 멈춘다. 결과 계약이 바뀐 릴리스에서 이전 워커가 만든 결과를 새 백엔드가 읽지 않게 한다. 릴리스가 마지막에 새 워커를 띄운다.
4. 정비 직전에 2의 백업을 다시 만든다. 허용 실행을 시작하고, 첫 비호환 마이그레이션이 커밋된 때부터 백엔드 전환까지
   이전 백엔드의 해당 조회가 실패한다. 이 시간은 남은 Flyway·백엔드 기동·전환 검사 시간이다.
   백엔드 전환부터 프론트 전환까지는 이전 화면이 새 API를 호출하므로 API 계약 변경도 이 사이에 영향을 준다.
5. Summary의 `success`·세 완료 항목, `flyway_schema_history`의 새 버전 성공, 공고 목록·상세, 바뀐 기능 화면, 워커 healthy와
   백엔드 오류 로그를 확인한다.
6. 마이그레이션이 중간에 실패하면 앞서 커밋된 버전 때문에 이전 백엔드도 정상 동작하지 않을 수 있다. 고친 릴리스로 전방 수정하거나
   백엔드를 멈춘 뒤 4의 백업을 복원하고 이전 이미지를 다시 연결한다. 복원은 백업 이후 쓰기를 잃으므로 그 범위를 먼저 확인한다.

### 공고 단지 연결 표 다시 맞추기

`V20261227_03`은 공고 단지의 연결을 `announcement_complexes.housing_complex_id`에서 `announcement_complex_links`로 옮긴다. 두 색상이 함께
떠 있는 동안 이전 백엔드로 들어온 연결은 옛 열에만 적히고 새 백엔드는 읽지 않는다. 이 마이그레이션을 처음 적용한 배포에서는 이전 백엔드가
완전히 멈춘 직후, 롤백했다가 다시 배포했을 때도 같은 때에 아래를 한 번 실행한다. 옛 열에 값이 있으면 표보다 옛 열이 최신이다. 새 백엔드는 한 곳만
이은 공고 단지의 옛 열과 표에 같은 단지를 적으므로, 둘이 다르면 이전 백엔드가 이은 것이다.

```sql
BEGIN;
-- 이전 백엔드가 이었거나 다른 단지로 바꾼 공고 단지
DELETE FROM announcement_complex_links link USING announcement_complexes complex
WHERE link.announcement_complex_id = complex.id AND complex.housing_complex_id IS NOT NULL
  AND link.housing_complex_id <> complex.housing_complex_id;
INSERT INTO announcement_complex_links (announcement_complex_id, housing_complex_id)
SELECT id, housing_complex_id FROM announcement_complexes WHERE housing_complex_id IS NOT NULL
ON CONFLICT DO NOTHING;
-- 이전 백엔드가 푼 공고 단지. 옛 열이 비었는데 표에 두 곳 이상이면 새 백엔드가 여러 곳에 이은 것이므로 둔다.
DELETE FROM announcement_complex_links link USING announcement_complexes complex
WHERE link.announcement_complex_id = complex.id AND complex.housing_complex_id IS NULL
  AND (SELECT count(*) FROM announcement_complex_links other WHERE other.announcement_complex_id = complex.id) = 1;
COMMIT;
```

### 이전 백엔드가 멈춘 뒤 신청자격 값 다시 맞추기

두 색상이 함께 떠 있는 동안 이전 백엔드는 예전 기준으로 회원 정보와 신청자격을 저장한다. 아래 두 마이그레이션을 처음 적용한 배포에서는 이전 백엔드가
완전히 멈춘 직후, 롤백했다가 다시 배포했을 때도 같은 때에 `backend/src/main/resources/db/migration/`의 두 파일을 한 번 더 실행한다. 예전 값이 남은 행만 고르므로 다시 실행해도 된다.

| 파일 | 다시 맞추는 값 |
|---|---|
| `V20261222_01` | '미혼'만 받게 저장된 신청자격을 '미혼 또는 한부모'로 바꾼다 |
| `V20261227_01` | 부부인데 가족 수가 1명인 답을 비워 그 회원을 다시 판정한다 |

```shell
psql --single-transaction -v ON_ERROR_STOP=1 -f <마이그레이션 파일>
```

### 새 수집과 알림을 쓴 뒤 이전 버전으로 되돌리기

이전 버전은 평면도(`V20261228_03`)·지난 모집 결과(`V20261228_05`)·관리비(`V20261228_08`) 수집의 실행 유형을 모른다. 그 수집이 실행 중인 채
되돌리면 이전 버전이 중단된 실행을 정리하지 못해 새 수집을 시작하지 못한다. `내 조건에 맞는 공고` 알림은 받을 회원이 정해져 있는데, 이전 버전은
이를 읽지 못해 그 단지·지역을 구독한 회원 모두에게 새 공고 알림으로 보낸다.

`자동 수집·추출`을 끄고 실행 중인 수집이 없는지 확인한 뒤, 되돌리기 직전에 아래를 한 번 실행한다.

```sql
BEGIN;
DELETE FROM data_pipeline_executions
WHERE type IN ('FLOOR_PLAN_COLLECTION', 'RECRUITMENT_RESULT_COLLECTION', 'MAINTENANCE_FEE_COLLECTION');
DELETE FROM external_data_collection_failures
WHERE source IN ('LH_ANNOUNCEMENT_PAGE', 'LH_RECRUITMENT_RESULT', 'KAPT_COMPLEX', 'KAPT_MAINTENANCE_FEE');
UPDATE notification_outbox_events SET status = 'SKIPPED'
WHERE status = 'PENDING' AND event_key LIKE 'ELIGIBLE_DISCOVERY:%';
COMMIT;
```

받은 평면도·관리비·모집 결과는 지우지 않으며 이전 버전은 읽지 않는다. 매입임대 주택목록을 저장했다면 아래 절차도 함께 따른다.

### 매입임대를 저장한 뒤 이전 버전으로 되돌리기

`V20261227_02` 이전의 백엔드는 공급유형 `PURCHASED_RENTAL`을 모른다. 매입임대 공고나 건물이 하나라도 있으면 그 행이 든 공고 목록, 단지 목록과
지도가 통째로 실패하고, 롤백 도구도 공고 조회에 실패해 전환하지 않는다.
이전 버전에서는 매입임대가 '기타'로 보이고 집별 면적과 금액은 보이지 않는다. 저장한 집은 지우지 않는다.

1. 운영 홈의 `자동 수집·추출`을 끄고, 새 버전을 다시 배포해 공급유형을 되돌릴 때까지 켜지 않는다. 이전 버전은 매입임대 공고문도 AI로 추출하고, 자동 공개가 켜져 있으면 판정을
   통과하면 건설임대 공급표로 공개한다. 그동안 다른 공고의 자동 수집·추출도 멈춘다.
2. 관리자 저장을 멈추고, 되돌리기 직전에 아래를 한 번 실행한다. 도로명주소와 이름이 같은 '기타' 단지가 있으면 중복 제약으로 전체가 취소되니, 오류에 나온
   단지를 먼저 확인한다.

```sql
BEGIN;
CREATE TABLE IF NOT EXISTS purchased_rental_rollback (source TEXT NOT NULL, id BIGINT NOT NULL, PRIMARY KEY (source, id));
INSERT INTO purchased_rental_rollback
SELECT 'announcements', id FROM announcements WHERE supply_type IN ('PURCHASED_RENTAL', '매입임대')
UNION ALL
SELECT 'housing_complexes', id FROM housing_complexes WHERE supply_type IN ('PURCHASED_RENTAL', '매입임대')
ON CONFLICT DO NOTHING;
UPDATE announcements SET supply_type = 'ETC'
WHERE id IN (SELECT id FROM purchased_rental_rollback WHERE source = 'announcements');
UPDATE housing_complexes SET supply_type = 'ETC'
WHERE id IN (SELECT id FROM purchased_rental_rollback WHERE source = 'housing_complexes');
COMMIT;
```

새 버전을 다시 배포해 이전 백엔드가 멈춘 뒤에는 공급유형을 되돌리고, 위의 [공고 단지 연결 표 다시 맞추기](#공고-단지-연결-표-다시-맞추기)도 실행한다.
그다음 `자동 수집·추출`을 다시 켠다.

```sql
BEGIN;
UPDATE announcements SET supply_type = 'PURCHASED_RENTAL'
WHERE supply_type = 'ETC' AND id IN (SELECT id FROM purchased_rental_rollback WHERE source = 'announcements');
UPDATE housing_complexes SET supply_type = 'PURCHASED_RENTAL'
WHERE supply_type = 'ETC' AND id IN (SELECT id FROM purchased_rental_rollback WHERE source = 'housing_complexes');
DROP TABLE purchased_rental_rollback;
COMMIT;
```

## 배포 실패 시

Actions의 실패 단계와 서버의 실제 브랜치·커밋·컨테이너 상태·로그를 확인한다.
Git 갱신 실패, 빌드 실패와 healthcheck 실패를 구분하며 비밀값이나 전체 환경변수를 출력하지 않는다.
컨테이너를 일괄 내리거나 볼륨을 삭제해 해결하지 않는다.

백엔드 로그에 `canceling statement due to lock timeout`(SQL State `55P03`)이 있으면 다른 세션이 쥔 테이블 때문에
마이그레이션이 5초 안에 락을 얻지 못한 것이다. 그 마이그레이션은 롤백된다.
후보의 첫 기동이 실패하거나 180초 안에 준비되지 못하면 배포 도구가 후보를 멈추고 경로는 그대로 둔다. 배포가 실패한 뒤에 후보가 혼자 재시도하다 마이그레이션을 적용해
이전 백엔드가 쓰는 스키마를 바꾸지 않게 하기 위해서다. 오류에 `is still running`이 있으면 후보를 멈추지 못한 것이므로 먼저 직접 멈춘다.
후보를 멈췄어도 그 전에 끝난 마이그레이션과 멈추기까지 최대 40초 사이에 끝난 마이그레이션은 적용된 채 남는다. `flyway_schema_history`에서 어디까지 적용됐는지
확인하고, 이전 백엔드가 그 스키마에서 동작하는지 본다. 끝나지 못한 파일은 롤백된다. 한 문장이 DB 소켓 시간 제한(기본 120초)을 넘거나
기동까지 합쳐 180초를 넘는 파일은 다시 배포해도 끝나지 않으므로 나눈다.
다시 배포하기 전에 주 DB의 `pg_stat_activity`에서 오래 열린 트랜잭션(`xact_start`)을 찾아 원인을 확인한다.
이 설정이 들어간 백엔드가 연 세션은 앱 서버가 연결을 닫지 못하고 죽어도 DB가 약 90초 뒤에, 트랜잭션을 연 채 멈춘 세션은 5분 뒤에 끊는다.
그 전 버전 백엔드나 psql 같은 다른 도구가 연 세션은 남으므로 직접 확인해 정리한다.

이미 적용된 마이그레이션은 파일·이력·checksum을 임의로 바꾸거나 repair하지 않는다.
앱만 이전 버전으로 되돌릴 수 있는지는 각 기능의 호환성·복구 절차와 대상 DB 상태로 판단한다.
이 문서의 존재는 실제 개발·운영 배포나 별도 스키마 점검의 성공 증거가 아니다.

# 프론트엔드 구조

아래 코드 경로는 `frontend/` 기준이다. 기능 폴더 안의 파일명은 해당 모듈 기준으로 표시한다.

## 탐색 화면

`src/public-housing/PublicHousingExplorer.tsx`는 지도, 목록, URL과 상세 화면을 연결한다.
기능별 상태와 변환은 아래 모듈이 소유한다. 화면이 사용하는 같은 상태를 다른 계층에 복제하지 않는다.

| 위치 | 책임 |
| --- | --- |
| `complexes/useComplexResults.ts` | 단지 첫 페이지·더보기·재시도, 요청 취소와 늦은 응답 차단, 적용된 지도 범위 |
| `announcements/` | 공고 목록 조회와 공고 탭 상태 |
| `filters/AnnouncementFilterPanel.tsx` | 공고 필터 입력·적용·초기화 |
| `filters/ComplexFilterToolbar.tsx` | 단지 필터 팝오버·모바일 시트와 적용 동작 |
| `filters/ComplexFilterFields.tsx` | 두 단지 필터 UI가 사용하는 입력 필드 |
| `filters/searchFilterForm.ts`, `complexFilterTopics.ts`, `complexFilterPresentation.ts` | 두 화면의 폼 해석, 주제별 조건 교체, 선택값 표시 |
| `filters/RegionFilterFields.tsx`, `src/housing/searchFilterOptions.ts` | 두 필터가 공유하는 지역 선택 UI·조회·취소·fallback과 옵션(화면별 CSS·로딩 문구는 호출부 소유) |
| `src/explorer-location/detailLocation.ts`, `navigation/detailHistory.ts` | 상세 URL와 history state의 검증·변환 |
| `detail/HousingDetailStatePanel.tsx` | 단지·공고 상세의 로딩·미발견·오류 표시와 포커스·닫기 |
| `announcements/*Presentation.ts`, `complexes/*Presentation.ts`, `src/maps/mapMarkerPresentation.ts` | API 모델에서 카드·상세·마커 표시 모델로 변환 |
| `src/housing/` | 공고·단지·지역 모델과 API 저장소, 값 표기(금액·면적·라벨)와 HTTP(S) 링크 정책 |
| `src/street-view/` | PC 단지 거리뷰의 실행 정보·지도 영역·출입구 핀·시도 결과와 별도 iframe SDK 수명주기 |

목록 요청 성공 후의 스크롤·강조 초기화와 지도 정책은 Explorer에 둔다.
URL은 공유 가능한 필터·상세 선택을 소유하고, history state는 상세 간 이동의 복귀 대상과 포커스 정보를 가진다.
컴포넌트 분리는 줄 수보다 별도 상태·부수효과·검증 가능한 계약을 기준으로 한다.

`AnnouncementFilterPanel`에는 실제 사용하는 공고 조건만 있다. 단지 조건을 추가할 때는
`ComplexFilterToolbar`를 수정한다. 두 필터가 제공하는 모집 상태와 적용 시점 차이를 유지한다.
입력 폼을 적용 조건의 key로 교체할 때는 새 폼 안에 포커스를 복원한다.

## 지도 SDK 경계

`src/maps/naver/NaverMap.tsx`가 SDK 로딩, 지도 인스턴스, 이벤트와 overlay 수명주기를 소유한다.

- `naverMapTypes.ts`: 이 연동에서 필요한 SDK·마커·카메라 계약.
- `mapCamera.ts`: SDK 좌표의 유한성·위경도 범위 검증, bounds 변환과 카메라 이동 계산.
- `markerData.ts`: 마커 종류·표시 데이터와 내용 비교 키.
- `markerOverlays.ts`: overlay 생성·갱신·선택·포커스·이벤트 해제.
- `regionBoundaryOverlay.ts`: 지역 경계 polygon 생성과 해제.

지도 객체를 새 전역 상태로 옮기지 않는다. 추가한 SDK 이벤트와 DOM 핸들러는 해당 소유자에서 해제한다.
마커 표시 필드를 추가하면 내용 비교 키와 갱신 행동 테스트도 함께 확인한다.

거리뷰는 기존 GL 로더와 분리한다. Explorer의 기능 전용 `useStreetView`가 실행 정보와 세션을,
`StreetViewEntry`가 버튼·설명을, `StreetViewPanel`이 상세 옆 지도 영역을 표시한다. 지도와 상세는
마운트를 유지하고 목록은 DOM·스크롤을 보존한 채 숨긴다. 검색·목록·상세 전환은 Explorer에서 연결한다.
`StreetViewFrame`은 자식 문서 메시지와 초기화 기한을 소유한다. 별도 `street-view.html`의
`runtime.ts`는 파노라마 SDK와 출입구 마커를 관리한다. API·이벤트 수집과 SDK 실행 경계,
제공 정책은 [단지 주변 거리뷰](../../features/search/street-view-ui.md)를 따른다.

## 관리자와 API

- `src/api/apiBaseUrl.ts`는 기본 주소 정책만 공유한다. CSRF, 인증, 응답 검증과 오류는 각 API 모듈이 소유한다.
- 주소 결정 시점도 계약이다. 관리자 API·알림 취소 API는 모듈 초기화, repository는 생성, 사용자 인증·통합 검색·첨부파일은 호출 시점의 환경 설정을 사용한다. 명시적 빈 repository 주소는 환경 기본값보다 우선한다.
- `src/api/httpErrorBody.ts`는 공개 repository와 거리뷰 API의 오류 body 해석·AbortError 재전파만 공유한다. 오류 class와 기본 메시지는 각 repository에 둔다.
- `admin/management/api.ts`는 HTTP 요청, `managementContract.ts`는 관리 모델과 응답 검증을 담당한다.
- `ManagementSummaryTable`과 `ManagementStatus`는 목록·상세·선택 화면에서 실제 공유하는 표시다.
- `ManagementWorkspace`는 단지·공고 표와 등록·편집 영역을 한 페이지에 배치한다. 선택 항목은 경로, 검색·페이지는 쿼리가 소유하며 저장·삭제·복구 후 목록을 다시 조회한다. 기존 상세 URL과 `returnTo` 검색 조건도 지원한다.
- 공고 직접 입력 중 새 단지를 등록해 연결할 수 있다. 선택 단지의 기관·유형·PNU·단지명을 가져오고 공고명 등 작성 중인 입력은 보존한다. 단지 등록의 19자리 PNU는 법정동·시도·시군구 코드를 채우며 주소·좌표는 추정하지 않는다.
- `admin/ingest/PipelineResult.tsx`는 실행 제어와 실행 이력이 공유한다. 폴링·실행·중지는 `DataPipelineControl`에 남는다.
- `admin/registration/registrationOptions.ts`는 두 등록 폼의 옵션을 공유한다. 관리 검색의 더 넓은 허용 값과 합치지 않는다.
- 등록 페이지 테스트는 검증 대상과 함께 `admin/registration/RegistrationPages.test.tsx`에 둔다.
- 일정 편집은 편집 시작마다 최신 서버 값에서 draft를 만든다. 제출은 FormData 한 번과 기존 `formValues`를 사용해 native 입력의 빈값·숫자·날짜 정규화를 보존한다.
- 공급 편집은 최초 연결 단지와 새 선택 단지의 조회를 같은 소유자에서 취소한다. 이전 응답이 최신 주택형 선택을 덮지 않게 한다.

## 알림과 세션 변경

`NotificationInterestProvider`가 상태 조회·신청/취소·세션 초기화의 요청 세대를 함께 관리한다.
홈의 `NotificationInterestSessionControl`은 성공한 로그아웃을 이 소유자에게 전달한다.
검색 화면을 다시 mount하거나 별도 전역 인증 상태를 추가하지 않는다.
모달의 키보드 순환에는 이메일 입력, 활성 버튼과 도움 링크를 포함한다.

## 문서 미리보기

`src/public-housing/documents/useDocumentSearchShortcuts.ts`는 PDF·HWP 모달 내부의 검색 열기·닫기 단축키와 이벤트 정리만 공유한다.
문서별 검색 상태, IME·debounce 처리, Blob·worker·객체 URL 수명주기는 기존 뷰어가 계속 소유한다.

## 공개 페이지 프리렌더와 색인 정책

검색엔진과 AI 크롤러가 JS 없이도 제목·본문·내부 링크를 읽도록 색인 대상 경로를 빌드 시 HTML로 만든다.

- 경로별 정책의 원본은 `src/prerender/siteRoutes.ts` 하나다. 색인 대상(`PUBLIC_ROUTES`), 크롤링을 막는 비공개 경로, 크롤링은 허용하고 색인만 막는 경로를 나눈다. `siteRoutes.test.ts`가 `public/robots.txt`와 `nginx/app.conf`를 이 목록과 맞춘다.
- `npm run build`는 `src/prerender/renderPage.ts`를 SSR 번들(`.prerender/`)로 만들고, `scripts/prerender.mjs`가 jsdom 전역 위에서 경로별 첫 화면을 렌더링해 `dist/prerendered/<경로>/index.html`에 쓴다. h1 1개, 최소 본문, 내부 링크 중 하나라도 없으면 빌드가 실패한다. 같은 단계에서 사이트맵 인덱스 `dist/sitemap.xml`과 색인 대상만 담은 `dist/sitemaps/static.xml`, 단지·공고·지역 페이지용 공통 head `dist/prerendered/shared-head.html`을 만든다. 빌드 환경에 Git 이력이 없어 정적 사이트맵에는 `lastmod`를 넣지 않는다.
- `src/prerender/pageHead.ts`가 경로별 제목·설명·`og:url`과 대표 주소(canonical)를 프리렌더 HTML의 head에 넣고, 첫 주소가 옮겨 가는 `/explore`에는 `WebSite`·`Organization` 구조화 데이터를 넣는다. 빈 SPA 셸(`index.html`)은 로그인·관리·없는 주소에도 쓰이므로 canonical을 넣지 않는다. 앱은 이 태그를 런타임에 바꾸지 않는다.
- 브라우저는 `createRoot`로 화면을 새로 그리므로 프리렌더 HTML은 첫 표시와 크롤러용이다. effect는 실행되지 않아 API 데이터가 필요한 화면은 로딩 상태로 기록된다.
- `useSyncExternalStore`는 세 번째 인자(서버 스냅샷)를 함께 넘긴다. 없으면 프리렌더가 실패한다.
- Nginx는 색인 대상에 프리렌더 HTML을, 그 밖의 앱 경로에 빈 SPA 셸(`index.html`)과 `X-Robots-Tag: noindex`를, 앱에 없는 경로에 SPA 셸과 404를 준다. 끝 슬래시와 `/index.html`은 308로 정리한다. 설정은 `nginx/app.conf`가 소유하며 `python3 -B tests/deployment/test_frontend_routes.py`(Docker 필요)로 응답 코드를 확인한다.
- 첫 주소 `/`는 Nginx가 쿼리를 붙인 채 `/explore`로 308 이동한다. `/`에 다른 화면을 두게 되어도 바로 보이도록 `Cache-Control: no-store`를 붙여 브라우저가 이동을 저장하지 않게 한다. Nginx가 없는 개발 서버에서는 앱이 같은 주소로 옮긴다.
- 운영 도메인 외 호스트(개발 서버 등)의 noindex는 Caddy가 담당한다. [Caddy 서버 진입점](../../operations/caddy-ingress.md#도메인-이동과-검색-색인)을 따른다.

## 단지·공고·지역 고유 주소

검색 결과와 공유 링크가 단지·공고·지역마다 다른 주소와 HTML을 갖게 한다.

| 주소 | 사람이 보는 화면 | 크롤러·링크 미리보기가 받는 HTML |
|---|---|---|
| `/complexes/{id}` | 단지 상세가 열린 지도 화면 | 백엔드 `GET /api/v1/seo/pages/complexes/{id}` |
| `/announcements/{id}` | 공고 상세가 열린 지도 화면 | 백엔드 `GET /api/v1/seo/pages/announcements/{id}` |
| `/regions/{시·도 2자리 또는 시·군·구 5자리}[/{공급 유형}]` | 주소를 유지한 채 그 지역을 고르고 공급 유형을 거른 지도 화면 | 백엔드 `GET /api/v1/seo/pages/regions/…` |
| `/sitemaps/{complexes,announcements,regions}.xml` | – | 백엔드 `GET /api/v1/seo/sitemaps/{이름}.xml` |

- 앱 안의 지도 화면은 상세·지역을 계속 `/explore?complexId=…`, `?boundaryRegionCode=…&complexRentalTypes=…` 쿼리로 다루고, `src/public-housing/navigation/useExplorerLocation.ts`가 주소창에서만 상세·지역 주소로 바꾼다. 변환 규칙은 `src/explorer-location/detailLocation.ts`와 `regionPath.ts`가 소유한다. 상세를 닫으면 `/explore`로 돌아가고 필터·지도 위치 쿼리는 유지한다.
- 지역 주소에서는 지역과 공급 유형 조건이 그대로인 동안 주소를 유지하고, 사용자가 조건을 바꾸면 `/explore`로 넘어간다. 앱이 들어오자마자 다른 주소로 바꾸면 검색엔진이 JS 이동으로 보고 지역 페이지를 색인하지 않을 수 있기 때문이다.
- 예전 `/explore?complexId=…`·`?announcementId=…` 링크는 Nginx가 상세 주소로 308 이동하고, 앱은 남은 상세 쿼리를 지운다.
- 동의 배너, PostHog·유입 건수 경로, 로그인 복귀, 의견 보내기 창, 마이페이지 복귀는 `explorerPagePath()`로 상세·지역 주소도 지도 화면(`/explore`)으로 본다. 분석에는 ID 없는 `/explore`로 기록한다.
- 페이지 HTML은 백엔드 `seo` 패키지가 페이지별 제목·설명·canonical·구조화 데이터와 본문을 만들고, 프론트 Nginx가 SSI(`<!--# include virtual="/__seo-head" -->`)로 이 빌드의 공통 head(스크립트·스타일·대표 이미지)를 끼운다. 블루·그린 프론트는 Edge Nginx(`edge-nginx`)를 거쳐 활성 백엔드에서 받는다(`nginx/api-disabled.conf`).
- 백엔드의 308은 그대로 내보낸다. 404는 상태를 유지한 채 앱 셸로 바꿔 배포 순서나 롤백으로 페이지 API가 없는 백엔드가 응답해도 앱이 열린다. 백엔드 장애(5xx·연결 실패)에도 앱 셸을 주되 상태 코드는 유지해 크롤러가 빈 셸을 색인하지 않게 한다. 압축 응답에는 SSI가 적용되지 않아 백엔드에 압축을 요청하지 않는다. 형식이 맞지 않는 주소는 Nginx가 404로 응답한다.
- 마감 공고와 현재 공고가 없는 단지도 페이지를 연다. 공고 목록에서 빠지는 공고(취소, 후속 공고가 있는 공고)와 공개 단지가 3곳 미만인 지역 페이지는 `noindex`로 응답하고 사이트맵에서 뺀다.

## 검증 위치

각 모듈 옆의 `*.test.ts(x)`가 가장 가까운 계약을 검증한다. 통합 연결은 `PublicHousingExplorer.test.tsx`,
지도 SDK 연결은 `NaverMap.test.tsx`, 지역 요청 경합은 `RegionFilterBehavior.test.tsx`에서 확인한다.
리팩터링 전에 기존 동작을 검증하는 테스트를 추가하고, 구조 변경 후에도 같은 사용자 행동을 확인한다.
최종 명령과 실제 브라우저 확인 범위는 [품질 게이트](testing.md)를 따른다.

## 회원 알림

`notifications/`가 개수 폴링·받은 알림·읽음·기기 푸시를 소유한다. `PublicNotificationLayout`이 기존 관심 설정, 알림함, 푸시 Provider를 한 번 배치한다. Firebase는 `firebasePushSdk` 경계에서 지연 로딩하며 `firebasePushClient`가 계정·버전·콜백 수명을 관리한다. `workers/`는 별도 WebWorker 타입 설정과 Vite 빌드다.

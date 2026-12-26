import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { PdfCorrectionPage } from './admin/announcement-pdf/PdfCorrectionPage'
import { FailureReviewPage } from './admin/ingest/FailureReviewPage'
import { IngestPage } from './admin/ingest/IngestPage'
import { SourceDataPage } from './admin/ingest/SourceDataPage'
import { Link, Navigate, Route, Routes, matchRoutes, useLocation, useNavigationType } from 'react-router'
import { AdminAuthProvider } from './admin/auth/AdminAuthProvider'
import { ManagementWorkspace } from './admin/management/ManagementWorkspace'
import { AdminLayout } from './admin/auth/AdminLayout'
import { LoginPage } from './admin/auth/LoginPage'
import { RequireAdmin } from './admin/auth/RequireAdmin'
import { DefaultPublicHousingExplorer } from './public-housing/DefaultPublicHousingExplorer.tsx'
import { rememberExplorerPath } from './user/auth/loginReturn'
import { BrandLink } from './BrandLink'
import { NotificationInterestSessionControl } from './notifications/interest/NotificationInterest'
import { NotificationPage } from './notifications/interest/NotificationPage'
import { UserListPage } from './admin/users/UserListPage'
import { UserDetailPage } from './admin/users/UserDetailPage'
import { NotificationManagementPage } from './admin/notifications/NotificationSubscriptions'
import { FeedbackPage } from './feedback/FeedbackPage'
import { FeedbackLink } from './feedback/FeedbackLink'
import { pageBehind } from './explorer-location/pageBehind'
import { FeedbackPrompt } from './feedback/FeedbackPrompt'
import { NotificationDeliveriesPage } from './admin/notifications/NotificationDeliveriesPage'
import { OperationsHome } from './admin/operations/OperationsHome'
import { FeedbackListPage } from './admin/feedback/FeedbackListPage'
import { PrivacyBoundary, PrivacyPolicyPage, PrivacySettingsPage } from './privacy/Privacy'
import { ProductAnalyticsBoundary } from './analytics/ProductAnalyticsBoundary'
import { CampaignStatsBoundary } from './analytics/CampaignStatsBoundary'
import { PublicNotificationLayout } from './notifications/PublicNotificationLayout'
import { LandingPage } from './landing/LandingPage'
import { hasExplorerState } from './landing/explorerState'
import { LoginPage as UserLoginPage } from './user/auth/LoginPage'
import { noteRoute } from './design-system/dialogBack'
import { useMobileViewport } from './design-system/useMobileViewport'
import { isInvalidExplorerPath, toExplorerQueryLocation, toPublicLocation } from './explorer-location/detailLocation'
import { clearLoginReturn, isAdminPath, loginReturnForBack, safeLoginReturn } from './user/auth/loginReturn'
import { ExplorerReturnContext } from './explorer-location/ExplorerReturnContext'
import { MobileInstallProvider } from './install/MobileInstallProvider'
import { Icon } from './design-system/components/Icon'

function LandingEntry() {
  const { search, hash } = useLocation()
  // Keep existing detail, filter, map and authentication links usable.
  return hasExplorerState(search)
    ? <Navigate to={{ pathname: '/explore', search, hash }} replace />
    : <LandingPage />
}

// `/explore`와 상세·지역 주소는 같은 Home을 써서 상세를 여닫을 때 지도를 다시 만들지 않는다.
function Home() {
  const location = useLocation()
  if (isInvalidExplorerPath(location.pathname)) return <NotFound />
  return <ExplorerHome />
}

function ExplorerHome() {
  const location = useLocation()
  useEffect(() => { rememberExplorerPath(location.pathname + location.search + location.hash) }, [location])
  const navigationType = useNavigationType()
  const [backReturn] = useState(() => navigationType === 'POP'
    ? { key: location.key, url: loginReturnForBack(location.pathname + location.search + location.hash) }
    : null)
  const returnUrl = useRef<string | null>(null)
  useEffect(() => { if (backReturn?.url) clearLoginReturn() }, [backReturn])
  if (backReturn?.url && backReturn.key === location.key) {
    return <Navigate to={backReturn.url} replace state={location.state} />
  }
  return (
    <ExplorerReturnContext value={returnUrl}>
      <div className="app-shell">
        <div className="service-rail-brand"><BrandLink /></div>
        <div className="service-rail-account"><FeedbackLink className="service-feedback-link"><Icon name="chat" />의견 보내기</FeedbackLink><NotificationInterestSessionControl presentation="rail" /></div>
        <main className="map-main"><DefaultPublicHousingExplorer showWelcome={false} /></main>
        <FeedbackPrompt />
      </div>
    </ExplorerReturnContext>
  )
}

function NotFound() {
  return (
    <main className="not-found-main">
      <BrandLink />
      <h1>페이지를 찾을 수 없어요.</h1>
      <p>입력한 주소를 다시 확인해 주세요.</p>
      <Link to="/explore">지도로 돌아가기</Link>
    </main>
  )
}

function LegacyLoginRedirect({ over = false }: { readonly over?: boolean }) {
  const { search, hash } = useLocation()
  const mobile = useMobileViewport()
  const params = new URLSearchParams(search)
  const returnTo = params.get('returnTo')
  // 관리자 화면에는 소셜 로그인 창이 없으므로 화면 크기와 관계없이 로그인 화면을 연다.
  if (mobile || isAdminPath(new URL(safeLoginReturn(returnTo), window.location.origin).pathname)) return <UserLoginPage over={over} />
  if (returnTo) {
    const target = new URL(safeLoginReturn(returnTo), window.location.origin)
    target.searchParams.set('login', params.get('login') === 'failed' ? 'failed' : 'required')
    return <Navigate to={target.pathname + target.search + target.hash} replace />
  }
  params.set('login', params.get('login') === 'failed' ? 'failed' : 'required')
  return <Navigate to={{ pathname: '/explore', search: `?${params}`, hash }} replace />
}

function LegacyIngestRedirect() {
  const { search, hash } = useLocation()
  const params = new URLSearchParams(search)
  const domain = params.get('domain') === 'complex' ? 'complexes' : 'announcements'
  params.delete('domain')
  return <Navigate to={{ pathname: `/admin/ingest/${domain}`, search: params.toString(), hash }} replace />
}

// 주소 데이터 화면은 지원을 종료했다. 예전 주소는 단지 수집 화면으로 보낸다.
function LegacyLocationsRedirect() {
  const { search } = useLocation()
  return <Navigate to={{ pathname: '/admin/ingest/complexes', search }} replace />
}

function AdminRoutes() {
  return (
    <AdminAuthProvider>
      <Routes>
        <Route element={<RequireAdmin />}>
          <Route element={<AdminLayout />}>
            <Route index element={<Navigate to="operations" replace />} />
            <Route path="operations" element={<OperationsHome />} />
            <Route path="ingest" element={<LegacyIngestRedirect />} />
            <Route path="ingest/announcements" element={<IngestPage domain="announcement" />} />
            <Route path="ingest/complexes" element={<IngestPage domain="complex" />} />
            <Route path="ingest-v2" element={<LegacyIngestRedirect />} />
            <Route path="complexes/:id?" element={<ManagementWorkspace resource="complexes" />} />
            <Route path="announcements/:id/pdf-correction" element={<PdfCorrectionPage />} />
            <Route path="announcements/:id?" element={<ManagementWorkspace resource="announcements" />} />
            <Route path="complex-coverage" element={<Navigate to="/admin/complexes" replace />} />
            <Route path="users" element={<UserListPage />} />
            <Route path="users/:id" element={<UserDetailPage />} />
            <Route path="notification-deliveries" element={<NotificationDeliveriesPage />} />
            <Route path="notification-subscriptions" element={<NotificationManagementPage />} />
            <Route path="feedback" element={<FeedbackListPage />} />
            <Route path="failures" element={<FailureReviewPage />} />
            <Route path="sources" element={<SourceDataPage />} />
            <Route path="locations" element={<LegacyLocationsRedirect />} />
          </Route>
        </Route>
        <Route path="*" element={<NotFound />} />
      </Routes>
    </AdminAuthProvider>
  )
}

export default function App() {
  const location = useLocation()
  const { pathname, search, hash, state } = location
  // 의견 보내기와 모바일 로그인은 보던 지도를 남겨 둔 채 그 위에 연다. 돌아올 때 지도를 다시 그리지 않는다.
  const background = pathname === '/feedback' || pathname === '/login' ? pageBehind(state) : null
  const over = background !== null
  useLayoutEffect(() => noteRoute(over), [location, over])
  // Use the same matching rules as Routes, including encoded paths, before
  // mounting privacy and analytics on the canonical public path.
  if (pathname !== '/explore' && matchRoutes([{ path: '/explore' }], { pathname })) {
    return <Navigate to={{ pathname: '/explore', search, hash }} state={state} replace />
  }
  // 예전 상세 링크(`/explore?complexId=1`)는 상세 주소로 바꿔 열고, 상세·지역 주소에 겹쳐 붙은 쿼리는 지운다.
  const detailPath = toPublicLocation(toExplorerQueryLocation({ pathname, search }), { pathname, search })
  if (detailPath.pathname !== pathname || detailPath.search !== search) {
    return <Navigate to={{ ...detailPath, hash }} state={state} replace />
  }
  return (
    <MobileInstallProvider>
    {pathname !== '/' && <PrivacyBoundary />}
    <ProductAnalyticsBoundary />
    <CampaignStatsBoundary />
    <Routes location={background ?? location}>
      <Route path="/" element={<LandingEntry />} />
      <Route element={<PublicNotificationLayout />}>
        <Route path="/explore" element={<Home />} />
        <Route path="/complexes/:complexId" element={<Home />} />
        <Route path="/announcements/:announcementId" element={<Home />} />
        <Route path="/regions/:regionCode" element={<Home />} />
        <Route path="/regions/:regionCode/:rentalType" element={<Home />} />
        <Route path="/notifications" element={<NotificationPage />} />
        <Route path="/mypage" element={<Home />} />
        <Route path="/mypage/:section" element={<Home />} />
      </Route>
      <Route path="/privacy" element={<PrivacyPolicyPage />} />
      <Route path="/privacy/:key/:version" element={<PrivacyPolicyPage />} />
      <Route path="/privacy/settings" element={<PrivacySettingsPage />} />
      <Route path="/login" element={<LegacyLoginRedirect />} />
      <Route path="/feedback" element={<FeedbackPage />} />
      <Route path="/admin/login" element={<LoginPage />} />
      <Route path="/admin/*" element={<AdminRoutes />} />
      <Route path="*" element={<NotFound />} />
    </Routes>
    {background && (pathname === '/login' ? <LegacyLoginRedirect over /> : <FeedbackPage />)}
    </MobileInstallProvider>
  )
}

import { rememberLoginReturn, readLoginReturn } from './loginReturn'
import { captureProductEvent, setProductAuthState, setReplaySensitive } from '../../analytics/productAnalytics'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { MemoryRouter, useLocation } from 'react-router'
import { beforeEach, afterEach, expect, it, vi } from 'vitest'
import { UserSessionControl } from './UserSessionControl'

vi.mock('../../analytics/productAnalytics', () => ({ captureProductEvent: vi.fn(), createAnalyticsId: () => 'modal-id', setProductAuthState: vi.fn(), setReplaySensitive: vi.fn() }))
beforeEach(() => vi.clearAllMocks())

afterEach(() => { sessionStorage.clear(); vi.unstubAllGlobals(); vi.unstubAllEnvs() })

it('로그인 버튼은 현재 화면에서 카카오와 구글 로그인 모달을 연다', async () => {
  vi.stubEnv('VITE_API_BASE_URL', 'https://api.example.com')
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 401, ok: false }))

  render(<MemoryRouter><UserSessionControl /></MemoryRouter>)

  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  const login = await screen.findByRole('button', { name: '로그인' })
  login.focus()
  fireEvent.click(login)
  const dialog = screen.getByRole('dialog', { name: '로그인' })
  expect(within(dialog).getByRole('link', { name: '카카오톡으로 로그인' })).toHaveAttribute(
    'href', 'https://api.example.com/api/auth/oauth2/authorization/kakao?policyVersion=privacy-2026-10-09-v1',
  )
  expect(within(dialog).getByRole('link', { name: 'Google로 로그인' })).toHaveAttribute(
    'href', 'https://api.example.com/api/auth/oauth2/authorization/google?policyVersion=privacy-2026-10-09-v1',
  )
  fireEvent.click(within(dialog).getByRole('button', { name: '로그인 닫기' }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(login).toHaveFocus()
})

it('로그인 상태와 로그아웃 버튼을 표시하고 로그아웃한다', async () => {
  const fetchMock = vi.fn()
    .mockResolvedValueOnce({ ok: true, json: async () => ({ id: 7 }) })
    .mockResolvedValueOnce({
      ok: true,
      json: async () => ({ token: 'csrf-token', headerName: 'X-XSRF-TOKEN' }),
    })
    .mockResolvedValueOnce({ ok: true })
  vi.stubGlobal('fetch', fetchMock)

  render(<MemoryRouter><UserSessionControl /></MemoryRouter>)

  expect(await screen.findByText('로그인됨')).toBeVisible()
  fireEvent.click(screen.getByRole('button', { name: '로그아웃' }))

  await waitFor(() => expect(screen.getByRole('button', { name: '로그인' })).toBeVisible())
  expect(fetchMock).toHaveBeenCalledWith(
    expect.stringContaining('/api/auth/logout'),
    expect.objectContaining({
      method: 'POST',
      credentials: 'include',
      headers: { 'X-XSRF-TOKEN': 'csrf-token' },
    }),
  )
})

it('상태 확인 실패 시 다시 확인할 수 있다', async () => {
  const fetchMock = vi.fn()
    .mockResolvedValueOnce({ status: 500, ok: false })
    .mockResolvedValueOnce({ status: 401, ok: false })
  vi.stubGlobal('fetch', fetchMock)

  render(<MemoryRouter><UserSessionControl /></MemoryRouter>)

  fireEvent.click(await screen.findByRole('button', { name: '로그인 상태 다시 확인' }))

  expect(await screen.findByRole('button', { name: '로그인' })).toBeVisible()
})

it('Escape로 모달을 닫고 로그인 버튼에 포커스를 돌린다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 401, ok: false }))
  render(<MemoryRouter><UserSessionControl /></MemoryRouter>)
  const login = await screen.findByRole('button', { name: '로그인' })
  login.focus()
  fireEvent.click(login)
  fireEvent(screen.getByRole('dialog'), new Event('cancel', { cancelable: true }))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(login).toHaveFocus()
})

it('모달 내용 클릭은 유지하고 배경 클릭은 닫는다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 401, ok: false }))
  render(<MemoryRouter><UserSessionControl /></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button', { name: '로그인' }))
  fireEvent.click(screen.getByRole('heading', { name: '로그인' }))
  const dialog = screen.getByRole('dialog')
  vi.spyOn(dialog, 'getBoundingClientRect').mockReturnValue(new DOMRect(100, 100, 400, 400))
  fireEvent.click(dialog, { clientX: 120, clientY: 120 })
  expect(dialog).toBeVisible()
  fireEvent.click(dialog, { clientX: 20, clientY: 20 })
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

function LocationDisplay() {
  const location = useLocation()
  return <output aria-label="현재 주소">{location.pathname}{location.search}{location.hash}</output>
}

it('실패 안내에 포커스를 주고 닫으면 실패 상태만 제거하며 다시 열 때 안내를 지운다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 401, ok: false }))
  render(<MemoryRouter initialEntries={['/?login=failed&region=seoul']}>
    <UserSessionControl /><LocationDisplay />
  </MemoryRouter>)
  const dialog = await screen.findByRole('dialog', { name: '로그인' })
  const alert = within(dialog).getByRole('alert')
  expect(alert).toHaveTextContent('로그인을 완료하지 못했어요.')
  expect(alert).toHaveTextContent('다시 시도해 주세요.')
  expect(alert).toHaveFocus()
  fireEvent.click(within(dialog).getByRole('button', { name: '로그인 닫기' }))
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/?region=seoul')
  fireEvent.click(screen.getByRole('button', { name: '로그인' }))
  expect(within(screen.getByRole('dialog')).queryByRole('alert')).not.toBeInTheDocument()
})

it('실패 복귀 후 세션 조회에 실패해도 로그인 제공자로 재시도할 수 있다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new Error('network')))
  render(<MemoryRouter initialEntries={['/?login=failed']}><UserSessionControl /></MemoryRouter>)
  const dialog = await screen.findByRole('dialog', { name: '로그인' })
  expect(within(dialog).getByRole('alert')).toHaveTextContent('다시 시도해 주세요.')
  expect(within(dialog).getByRole('link', { name: '카카오톡으로 로그인' })).toBeVisible()
})

it('지도 사이드바의 로그인 계정은 마이페이지에서 기존 로그아웃을 제공한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => ({ id: 1 }) }))
  render(<MemoryRouter><UserSessionControl presentation="rail" /></MemoryRouter>)
  const account = await screen.findByRole('link', { name: '마이페이지' })
  expect(account).toHaveAttribute('href', '/mypage')
  expect(screen.queryByRole('button', { name: '로그아웃' })).not.toBeInTheDocument()
})

it('로그인 조회는 브라우저 ID를 바꾸지 않고 상태와 명시적 모달 행동만 수집한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 401, ok: false }))
  render(<MemoryRouter><UserSessionControl /></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button', { name: '로그인' }))
  expect(setProductAuthState).toHaveBeenCalledWith('guest')
  expect(setReplaySensitive).toHaveBeenCalledWith('login_modal', true)
  expect(captureProductEvent).toHaveBeenCalledWith('login_modal_opened',
    { entry_point: 'button', login_modal_id: 'modal-id' }, { dedupeKey: 'login-modal:modal-id' })
  fireEvent.click(screen.getByRole('button', { name: '로그인 닫기' }))
  expect(captureProductEvent).toHaveBeenCalledWith('login_modal_closed', { login_modal_id: 'modal-id', reason: 'button' })
  expect(setReplaySensitive).toHaveBeenLastCalledWith('login_modal', false)
})

it('회원만 계정 아이콘 위의 알림 보관함과 알림 관리에 접근한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => ({ id: 1 }) }))
  render(<MemoryRouter><UserSessionControl presentation="rail" /></MemoryRouter>)
  expect(await screen.findByRole('button', { name: '알림 보관함' })).toHaveAttribute('aria-haspopup', 'dialog')
  fireEvent.click(screen.getByText('마이페이지'))
  expect(screen.getByRole('link', { name: '마이페이지' })).toHaveAttribute('href', '/mypage')
})

it('비회원 사이드바에는 알림 보관함을 표시하지 않는다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 401, ok: false }))
  render(<MemoryRouter><UserSessionControl presentation="rail" /></MemoryRouter>)
  await screen.findByRole('button', { name: '로그인' })
  expect(screen.queryByRole('button', { name: '알림 보관함' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: '알림 관리' })).not.toBeInTheDocument()
})

it('모바일 회원도 마이페이지 링크로 이동하며 계정 메뉴 행동을 수집한다', async () => {
  vi.stubGlobal('matchMedia', vi.fn().mockReturnValue({ matches: true, addEventListener: vi.fn(), removeEventListener: vi.fn() }))
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => ({ id: 1 }) }))
  render(<MemoryRouter><UserSessionControl presentation="rail" sessionOverride="signed-in" memberId="1" /><LocationDisplay /></MemoryRouter>)
  expect(screen.queryByRole('link', { name: '관리자 메뉴' })).toBeNull()
  expect(fetch).not.toHaveBeenCalled()
  fireEvent.click(await screen.findByRole('link', { name: '마이페이지' }))
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/mypage')
  expect(captureProductEvent).toHaveBeenCalledWith('account_menu_opened')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it('비회원의 보관함 직접 진입은 로그인 모달과 리다이렉트 계측을 유지한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ status: 401, ok: false }))
  render(<MemoryRouter initialEntries={['/?inbox=open&region=seoul']}>
    <UserSessionControl presentation="rail" /><LocationDisplay />
  </MemoryRouter>)

  const dialog = await screen.findByRole('dialog', { name: '로그인' })
  expect(captureProductEvent).toHaveBeenCalledWith('login_modal_opened',
    { entry_point: 'required_redirect', login_modal_id: 'modal-id' }, { dedupeKey: 'login-modal:modal-id' })
  fireEvent.click(within(dialog).getByRole('button', { name: '로그인 닫기' }))
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/?region=seoul')
})

vi.mock('../../privacy/usePrivacy', async (importOriginal) => {
  const original = await importOriginal<typeof import('../../privacy/usePrivacy')>()
  const notices = [{ key: 'PRIVACY_POLICY', version: 'privacy-2026-10-09-v1' }, { key: 'NOTIFICATION_NOTICE', version: 'notification-2026-10-09-v1' }]
  return { ...original, usePrivacyNotices: () => ({ notices, error: false, retry: vi.fn() }) }
})

it('모바일 OAuth 성공의 복귀 주소가 콜백 로그인 쿼리 정리보다 우선한다', async () => {
  rememberLoginReturn('/explore?boundaryRegionCode=11440#map', true)
  render(<MemoryRouter initialEntries={['/explore?login=required']}>
    <UserSessionControl sessionOverride="signed-in" /><LocationDisplay />
  </MemoryRouter>)
  await waitFor(() => expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/explore?boundaryRegionCode=11440#map'))
  expect(readLoginReturn(true)).toBeNull()
})

it('관리자 로그인 화면에서 시작한 소셜 로그인은 성공 뒤 보던 관리자 주소로 돌아간다', async () => {
  rememberLoginReturn('/admin/announcements?page=2', true)
  render(<MemoryRouter initialEntries={['/explore']}>
    <UserSessionControl sessionOverride="signed-in" /><LocationDisplay />
  </MemoryRouter>)
  await waitFor(() => expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/admin/announcements?page=2'))
})

it('마이페이지 진입은 URL에서 소비된 현재 지도 카메라도 보존한다', async () => {
  const { ExplorerReturnContext } = await import('../../explorer-location/ExplorerReturnContext')
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => ({ id: 7 }) }))
  render(<MemoryRouter initialEntries={['/explore?boundaryRegionCode=11']}><ExplorerReturnContext value={{ current: '/explore?boundaryRegionCode=11&mapLat=37.5&mapLng=127&mapZoom=14' }}><UserSessionControl presentation="rail" /></ExplorerReturnContext></MemoryRouter>)
  fireEvent.click(await screen.findByRole('link', { name: '마이페이지' }))
  expect(sessionStorage.getItem('toadzip:last-explore-path')).toBe('/explore?boundaryRegionCode=11&mapLat=37.5&mapLng=127&mapZoom=14')
})

it('알림에서 공고를 열고 돌아오면 보관함이 다시 불러오지 않고 보던 그대로 열린다', async () => {
  const { NotificationInboxContext } = await import('../../notifications/NotificationInboxContext')
  const { useNavigate } = await import('react-router')
  const item = { id: '9', announcementId: 398, title: '새 공고가 올라왔어요', content: null, createdAt: '2026-12-15T09:00:00Z', readAt: null, targetAvailable: true }
  const repository = { list: vi.fn().mockResolvedValue({ items: [item], nextCursor: null, readThrough: '9', totalCount: 1 }), read: vi.fn().mockResolvedValue(undefined) }
  const context = { userId: '1', unreadCount: 1, error: null, repository: repository as never, revision: 0, invalidate: vi.fn(), sessionExpired: vi.fn() }
  function Back() { const navigate = useNavigate(); return <button type="button" onClick={() => navigate(-1)}>뒤로</button> }
  render(<MemoryRouter initialEntries={['/explore?boundaryRegionCode=11']}><NotificationInboxContext.Provider value={context}><UserSessionControl presentation="rail" sessionOverride="signed-in" /></NotificationInboxContext.Provider><LocationDisplay /><Back /></MemoryRouter>)
  fireEvent.click(await screen.findByRole('button', { name: '알림 보관함' }))
  fireEvent.click(await screen.findByRole('button', { name: /새 공고가 올라왔어요/ }))
  await waitFor(() => expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/announcements/398'))
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()

  fireEvent.click(screen.getByText('뒤로'))
  const inbox = await screen.findByRole('dialog', { name: '알림 보관함' })
  expect(within(inbox).getByRole('button', { name: /새 공고가 올라왔어요/ })).toBeVisible()
  expect(repository.list).toHaveBeenCalledOnce()
  fireEvent.click(within(inbox).getByRole('button', { name: '알림 보관함 닫기' }))
  expect(screen.getByLabelText('현재 주소').textContent).toBe('/explore?boundaryRegionCode=11')
})

it('알림 보관함의 읽지 않은 수는 아이콘 우상단 배지로 붙인다', async () => {
  const { NotificationInboxContext } = await import('../../notifications/NotificationInboxContext')
  const context = { userId: '1', unreadCount: 2, error: null, repository: {} as never, revision: 0, invalidate: vi.fn(), sessionExpired: vi.fn() }
  render(<MemoryRouter><NotificationInboxContext.Provider value={context}><UserSessionControl presentation="rail" sessionOverride="signed-in" /></NotificationInboxContext.Provider></MemoryRouter>)
  const badge = await screen.findByLabelText('읽지 않은 알림 2개')
  const icon = badge.parentElement!
  expect(icon).toHaveClass('service-notification-inbox__icon')
  expect(icon.querySelector('svg')).not.toBeNull()
  const { readFileSync } = await import('node:fs')
  const { resolve } = await import('node:path')
  const css = readFileSync(resolve(process.cwd(), 'src/index.css'), 'utf8')
  expect(css).toMatch(/\.service-notification-inbox__icon\s*\{[^}]*position:\s*relative;/)
  expect(css).toMatch(/\.service-notification-inbox__icon > span\s*\{[^}]*position:\s*absolute;[^}]*top:/)
})

it('데스크톱 소셜 관리자에게 마이페이지 바로 위의 관리 화면 링크를 제공한다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(Response.json({ role: 'ADMIN' })))
  render(<MemoryRouter><UserSessionControl presentation="rail" sessionOverride="signed-in" memberId="42" /><LocationDisplay /></MemoryRouter>)

  const admin = await screen.findByRole('link', { name: '관리자 메뉴' })
  expect(admin.nextElementSibling).toBe(screen.getByRole('link', { name: '마이페이지' }))
  expect(admin).toHaveAttribute('href', '/admin')
  fireEvent.click(admin)
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/admin')
})

it('창 복귀 때 권한이 회수됐으면 관리자 메뉴만 숨긴다', async () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValueOnce(Response.json({ role: 'ADMIN' }))
    .mockResolvedValue(Response.json({}, { status: 403 })))
  render(<MemoryRouter><UserSessionControl presentation="rail" sessionOverride="signed-in" memberId="42" /></MemoryRouter>)
  await screen.findByRole('link', { name: '관리자 메뉴' })
  await act(async () => { fireEvent.focus(window) })
  expect(screen.queryByRole('link', { name: '관리자 메뉴' })).toBeNull()
  expect(screen.getByRole('link', { name: '마이페이지' })).toBeInTheDocument()
})

it('로그아웃 뒤 도착한 관리자 응답은 메뉴를 다시 표시하지 않는다', async () => {
  let resolve!: (response: Response) => void
  const promise = new Promise<Response>(done => { resolve = done })
  vi.stubGlobal('fetch', vi.fn(() => promise))
  render(<MemoryRouter><UserSessionControl presentation="rail" sessionOverride="signed-in" memberId="42" /></MemoryRouter>)
  await act(async () => {
    window.dispatchEvent(new Event('toadzip:session-ended'))
    resolve(Response.json({ role: 'ADMIN' }))
  })
  expect(screen.queryByRole('link', { name: '관리자 메뉴' })).toBeNull()
})

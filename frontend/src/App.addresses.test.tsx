import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter, useLocation, useNavigate } from 'react-router'
import { StrictMode } from 'react'
import { afterEach, expect, it, vi } from 'vitest'
import App from './App'

vi.mock('./public-housing/DefaultPublicHousingExplorer', () => ({
  DefaultPublicHousingExplorer: () => <h1>공공임대주택 지도</h1>,
}))

vi.mock('./notifications/interest/notificationInterestRepository', async (importOriginal) => {
  const original = await importOriginal<typeof import('./notifications/interest/notificationInterestRepository')>()
  return { ...original, notificationInterestRepository: original.createNotificationInterestRepository((...args) => globalThis.fetch(...args)) }
})

function NavigationProbe() {
  const location = useLocation()
  const navigate = useNavigate()
  return <><output aria-label="현재 주소">{location.pathname}{location.search}{location.hash}</output>
    <button onClick={() => void navigate(-1)}>뒤로</button></>
}

function open(path = '/') {
  return render(<StrictMode><MemoryRouter initialEntries={[path]}><App /><NavigationProbe /></MemoryRouter></StrictMode>)
}

afterEach(() => { vi.unstubAllGlobals(); vi.restoreAllMocks(); sessionStorage.clear() })

it.each([
  ['/', '/explore'],
  ['/?utm_source=share#how-it-works', '/explore?utm_source=share#how-it-works'],
])('첫 주소 %s는 소개 화면 없이 지도를 연다', (path, expected) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  open(path)
  expect(screen.getByLabelText('현재 주소').textContent).toBe(expected)
  expect(screen.getByRole('heading', { name: '공공임대주택 지도' })).toBeVisible()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
})

it.each([
  ['/?complexId=7', '/complexes/7'],
  ['/?announcementId=9&mapZoom=12', '/announcements/9?mapZoom=12'],
  ['/?boundaryRegionCode=11680', '/explore?boundaryRegionCode=11680'],
  ['/?complexMinDeposit=1000', '/explore?complexMinDeposit=1000'],
  ['/?login=failed', '/explore?login=failed'],
  ['/?inbox=open', '/explore?inbox=open'],
])('기존 탐색 공유 주소 %s의 상태를 보존한다', (path, expected) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  open(path)
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent(expected)
  expect(screen.getByRole('heading', { name: '공공임대주택 지도' })).toBeVisible()
})

it.each(['카카오톡으로 로그인', 'Google로 로그인'])('%s 선택 후 서버가 지정한 탐색 주소로 복귀한다', async (provider) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  const { unmount } = open('/explore')
  fireEvent.click(await screen.findByRole('button', { name: '로그인' }))
  const link = screen.getByRole('link', { name: provider })
  link.addEventListener('click', (event) => event.preventDefault(), { once: true })
  fireEvent.click(link)
  unmount()
  open('/explore')
  expect(screen.getByLabelText('현재 주소')).toHaveTextContent('/explore')
  expect(sessionStorage.getItem('toadzip:login-return-until')).toBeNull()
})

it.each([
  ['/', '/explore'], ['/explore', '/explore'], ['/?login=failed', '/explore?login=failed'],
])('저장소가 차단되어도 %s에서 탐색할 수 있다', (path, expected) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => { throw new Error('blocked') })
  vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => { throw new Error('blocked') })
  open(path)
  expect(screen.getByLabelText('현재 주소').textContent).toBe(expected)
})

it.each(['/explore/', '/EXPLORE///', '/%65xplore', '/explor%65/'])('탐색 주소 %s를 정규화하면서 공유 조건과 앵커를 보존한다', (path) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  open(`${path}?complexId=7&mapZoom=12#detail`)
  expect(screen.getByLabelText('현재 주소').textContent).toBe('/complexes/7?mapZoom=12#detail')
})

it.each(['/', '/explore/?complexId=7'])('%s에서 옮겨 간 뒤 뒤로 가면 그 전 화면으로 돌아간다', (path) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  render(<MemoryRouter initialEntries={['/unknown', path]}><App /><NavigationProbe /></MemoryRouter>)
  fireEvent.click(screen.getByRole('button', { name: '뒤로' }))
  expect(screen.getByLabelText('현재 주소').textContent).toBe('/unknown')
})

it.each([
  ['/regions/28200', '/regions/28200'],
  ['/regions/28/national-rental', '/regions/28/national-rental'],
  ['/regions/28200?boundaryRegionCode=11&mapZoom=12', '/regions/28200?mapZoom=12'],
])('지역 목록 주소 %s는 주소를 유지한 채 지도 화면을 연다', (path, expected) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  open(path)
  expect(screen.getByLabelText('현재 주소').textContent).toBe(expected)
  expect(screen.getByRole('heading', { name: '공공임대주택 지도' })).toBeVisible()
})

it.each(['/complexes/abc', '/announcements/0', '/regions/2820', '/regions/28200/unknown'])('잘못된 상세·지역 주소 %s는 없는 페이지로 보여 준다', (path) => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  open(path)
  expect(screen.getByRole('heading', { name: '페이지를 찾을 수 없어요.' })).toBeVisible()
})

it('서버 이동 뒤 상세 주소에 남은 상세 쿼리는 지우고 나머지 조건은 남긴다', () => {
  vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(null, { status: 401 })))
  open('/complexes/7?complexId=7&mapZoom=12')
  expect(screen.getByLabelText('현재 주소').textContent).toBe('/complexes/7?mapZoom=12')
})

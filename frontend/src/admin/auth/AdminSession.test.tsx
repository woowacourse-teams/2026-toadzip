import { act, fireEvent, render, screen } from '@testing-library/react'
import { useState } from 'react'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'

// 모듈이 채널을 열기 전에 바꿔 두고, 다른 탭 역할을 테스트가 맡는다.
const otherTab = vi.hoisted(() => {
  const tab = { sent: [] as unknown[], receive: (_: unknown) => {} }
  vi.stubGlobal('BroadcastChannel', class {
    addEventListener(_: string, listener: (event: { data: unknown }) => void) { tab.receive = data => listener({ data }) }
    postMessage(data: unknown) { tab.sent.push(data) }
  })
  return tab
})
import { requestManagementApi } from '../management/api'
import { useUnsavedChanges } from '../management/useUnsavedChanges'
import { AdminAuthProvider } from './AdminAuthProvider'
import { AdminLayout } from './AdminLayout'
import { RequireAdmin } from './RequireAdmin'

const admin = { loginIdentifier: 'admin', role: 'ADMIN', sessionTimeoutSeconds: 1800 }
const expiredTitle = '로그인이 풀렸습니다'
let loggedIn: boolean
let serverDown: boolean

beforeEach(() => {
  vi.useFakeTimers()
  loggedIn = true
  serverDown = false
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (serverDown) return Response.json({}, { status: 502 })
    // 서버는 로그인이 풀려도 CSRF 토큰을 준다.
    if (url.endsWith('/csrf')) return Response.json({ headerName: 'X-XSRF-TOKEN', token: 'token' })
    if (!loggedIn) return Response.json({ message: '관리자 로그인이 필요합니다.' }, { status: 401 })
    return Response.json(url.endsWith('/me') ? admin : { data: {} })
  }))
})
afterEach(() => { vi.useRealTimers(); vi.unstubAllGlobals(); vi.restoreAllMocks() })

function List() {
  const [error, setError] = useState(false)
  const load = (method?: string) => void requestManagementApi('/api/admin/announcements', method).then(() => setError(false), () => setError(true))
  return <><button onClick={() => load()}>다시 불러오기</button><button onClick={() => load('POST')}>저장</button>{error ? <p>불러오지 못함</p> : null}</>
}
function Editor() { useUnsavedChanges(true); return <List /> }
function Login() { return <p>로그인 화면 {(useLocation().state as { from: string }).from}</p> }

async function setup(entry = '/admin/announcements?page=2') {
  render(<MemoryRouter initialEntries={[entry]}><Routes>
    <Route path="/admin/login" element={<Login />} />
    <Route path="/admin" element={<AdminAuthProvider><RequireAdmin /></AdminAuthProvider>}><Route element={<AdminLayout />}>
      <Route path="announcements" element={<List />} /><Route path="edit" element={<Editor />} />
    </Route></Route>
  </Routes></MemoryRouter>)
  await flush()
}
const flush = () => act(async () => { await vi.advanceTimersByTimeAsync(0) })
const pass = (minutes: number) => act(async () => { await vi.advanceTimersByTimeAsync(minutes * 60_000) })
async function press(name: string) { fireEvent.click(screen.getByRole('button', { name })); await flush() }
const time = () => screen.getByRole('timer').textContent

it('남은 로그인 시간이 줄어들고 연장이나 다른 조회를 하면 처음부터 다시 센다', async () => {
  await setup()
  expect(time()).toBe('30:00')
  await pass(10)
  expect(time()).toBe('20:00')
  await press('로그인 연장')
  expect(time()).toBe('30:00')
  await pass(3)
  await press('다시 불러오기')
  expect(time()).toBe('30:00')
})

it('로그인이 풀린 뒤 다시 불러오기를 누르면 재로그인 창이 뜨고, 닫아도 다시 누르면 또 뜬다', async () => {
  await setup()
  loggedIn = false
  await press('다시 불러오기')
  expect(screen.getByRole('dialog', { name: expiredTitle })).toBeVisible()
  expect(screen.getByRole('button', { name: '다시 로그인' })).toHaveFocus()
  await press('닫기')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  await press('다시 불러오기')
  await press('다시 로그인')
  expect(screen.getByText('로그인 화면 /admin/announcements?page=2')).toBeVisible()
})

it('남은 시간이 다 되면 서버에 확인해 재로그인 창을 띄운다', async () => {
  await setup()
  await pass(29)
  loggedIn = false
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  await pass(1)
  await pass(0.1)
  expect(screen.getByRole('dialog', { name: expiredTitle })).toBeVisible()
})

it('다른 화면이 로그인을 이어 두었으면 시간이 다 돼도 창을 띄우지 않고 다시 센다', async () => {
  await setup()
  await pass(30)
  expect(time()).toBe('0:00')
  await pass(0.1)
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(time()).toMatch(/^(30:00|29:5\d)$/)
})

it('로그인이 풀린 채 저장해도 CSRF 응답을 로그인으로 보지 않는다', async () => {
  await setup()
  loggedIn = false
  await press('저장')
  expect(screen.getByRole('dialog', { name: expiredTitle })).toBeVisible()
  expect(time()).toBe('0:00')
})

it('저장하지 않은 입력이 있으면 새 창에서 로그인하고, 다른 탭에서 로그인되면 창이 닫힌다', async () => {
  const open = vi.spyOn(window, 'open').mockReturnValue(null)
  await setup('/admin/edit')
  loggedIn = false
  await press('다시 불러오기')
  await press('다시 로그인')
  expect(open).toHaveBeenCalledWith('/admin/login', '_blank', 'noopener')
  expect(screen.getByRole('button', { name: '다시 불러오기' })).toBeInTheDocument()
  otherTab.receive({ activeAt: Date.now(), expired: false })
  await flush()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(time()).toBe('30:00')
})

it('이 탭의 요청과 로그인 풀림을 다른 탭에 알린다', async () => {
  await setup()
  expect(otherTab.sent.at(-1)).toEqual({ activeAt: Date.now(), expired: false })
  loggedIn = false
  await press('다시 불러오기')
  expect(otherTab.sent.at(-1)).toEqual({ activeAt: null, expired: true })
})

it('서버 오류로 연장하지 못하면 재로그인 대신 다시 누르라고 알린다', async () => {
  await setup()
  await pass(1)
  serverDown = true
  await press('로그인 연장')
  expect(screen.getByRole('alert')).toHaveTextContent('연장하지 못했습니다')
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(time()).toBe('29:00')
})

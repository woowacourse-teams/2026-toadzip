import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { useLayoutEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { BrowserRouter, useLocation, useNavigate } from 'react-router'
import { afterEach, beforeEach, expect, it } from 'vitest'
import { ConditionModal } from '../user/conditions/ConditionModal'
import { noteRoute } from './dialogBack.ts'
import { closeDialog, showDialog } from './exitMotion.ts'
import { useBackToClose } from './useBackToClose.ts'

function Dialog({ name, onClose }: { readonly name: string; readonly onClose: () => void }) {
  const ref = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const dialog = ref.current
    showDialog(dialog)
    return () => closeDialog(dialog)
  }, [])
  return createPortal(<dialog ref={ref} aria-label={name} onCancel={(event) => { event.preventDefault(); onClose() }}>
    <button type="button" onClick={onClose}>{name} 닫기</button>
  </dialog>, document.body)
}

let routed: string[] = []
let over = false
function Screen() {
  const location = useLocation()
  const navigate = useNavigate()
  const [dialog, setDialog] = useState<'login' | 'nudge' | 'input' | null>(null)
  const [step, setStep] = useState(1)
  const [asking, setAsking] = useState(false)
  const [filter, setFilter] = useState(false)
  useBackToClose(filter, () => setFilter(false))
  useLayoutEffect(() => { noteRoute(over); routed.push(location.pathname) }, [location])
  return <>
    <p>{location.pathname}</p>
    <button type="button" onClick={() => void navigate('/detail')}>상세</button>
    <button type="button" onClick={() => setDialog('login')}>로그인</button>
    <button type="button" onClick={() => setFilter(!filter)}>필터</button>
    <button type="button" onClick={() => void navigate('/detail/filtered')}>값 고르기</button>
    {filter && <p>필터 열림</p>}
    <button type="button" onClick={() => void navigate('/login')}>덮는 화면</button>
    <button type="button" onClick={() => setDialog('nudge')}>소개</button>
    <button type="button" onClick={() => void navigate('/detail/new', { replace: true })}>주소 바꾸기</button>
    <button type="button" onClick={() => { setDialog(null); void navigate('/other') }}>다른 화면</button>
    {dialog === 'login' && <Dialog name="로그인 창" onClose={() => setDialog(null)} />}
    {dialog === 'nudge' && <Dialog name="소개 창" onClose={() => setDialog('input')} />}
    {dialog === 'input' && <ConditionModal variant="full" labelledBy="title" onCancel={() => setAsking(true)} stepsTaken={step - 1} onStepBack={() => setStep(step - 1)}>
      <h2 id="title">입력 창</h2><p>{step}단계</p><button type="button" onClick={() => setStep(step + 1)}>다음</button>
    </ConditionModal>}
    {asking && <Dialog name="그만둘까요" onClose={() => setAsking(false)} />}
  </>
}

const press = (name: string) => fireEvent.click(screen.getByText(name, { selector: 'button' }))
const settled = () => act(() => new Promise((resolve) => setTimeout(resolve, 60)))
const back = async () => { window.history.back(); await settled() }

beforeEach(async () => {
  window.history.pushState(null, '', '/list')
  render(<BrowserRouter><Screen /></BrowserRouter>)
  press('상세')
  await settled()
  routed = []
  over = false
})
afterEach(async () => { cleanup(); await settled() })

it('뒤로 가기는 떠 있는 창만 닫고 보던 화면은 그대로 둔다', async () => {
  press('로그인')
  await settled()
  await back()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(screen.getByText('/detail')).toBeInTheDocument()
  // 라우터는 주소가 움직였다고 보지 않는다.
  expect(routed).toEqual([])
  await back()
  expect(screen.getByText('/list')).toBeInTheDocument()
})

it('창을 직접 닫으면 뒤로 가기를 한 번 더 누르게 하지 않는다', async () => {
  press('로그인')
  await settled()
  press('로그인 창 닫기')
  await settled()
  expect(window.location.pathname).toBe('/detail')
  await back()
  expect(screen.getByText('/list')).toBeInTheDocument()
})

it('입력 창에서는 앞 단계로 가고, 첫 단계에서는 그만둘지 물으며 입력 창을 지킨다', async () => {
  press('소개')
  await settled()
  press('소개 창 닫기')
  await settled()
  press('다음')
  await settled()
  press('다음')
  await settled()
  await back()
  expect(screen.getByText('2단계')).toBeInTheDocument()
  await back()
  expect(screen.getByText('1단계')).toBeInTheDocument()
  await back()
  expect(screen.getByRole('dialog', { name: '그만둘까요' })).toBeInTheDocument()
  expect(screen.getByText('1단계')).toBeInTheDocument()
  await back()
  expect(screen.queryByRole('dialog', { name: '그만둘까요' })).not.toBeInTheDocument()
  expect(screen.getByText('1단계')).toBeInTheDocument()
  expect(window.location.pathname).toBe('/detail')
})

it.each([['창 닫기', () => press('로그인 창 닫기')], ['뒤로 가기', () => window.history.back()]])('창이 떠 있는 동안 바뀐 주소는 %s 뒤에도 남는다', async (_name, close) => {
  press('로그인')
  await settled()
  press('주소 바꾸기')
  await settled()
  close()
  await settled()
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  expect(window.location.pathname).toBe('/detail/new')
  expect(screen.getByText('/detail/new')).toBeInTheDocument()
  await back()
  expect(screen.getByText('/list')).toBeInTheDocument()
})

it('창에서 다른 화면으로 갔다가 돌아오면 창이 쓰던 칸을 지나 한 번에 앞 화면으로 간다', async () => {
  press('로그인')
  await settled()
  press('다른 화면')
  await settled()
  await back()
  await waitFor(() => expect(screen.getByText('/detail')).toBeInTheDocument())
  await back()
  expect(screen.getByText('/list')).toBeInTheDocument()
})

it('필터를 연 채 값을 골라 주소가 쌓여도 뒤로 가기는 필터만 닫고 고른 값은 남긴다', async () => {
  press('필터')
  await settled()
  press('값 고르기')
  await settled()
  await back()
  expect(screen.queryByText('필터 열림')).not.toBeInTheDocument()
  expect(window.location.pathname).toBe('/detail/filtered')
  await back()
  expect(screen.getByText('/detail')).toBeInTheDocument()
  await back()
  expect(screen.getByText('/list')).toBeInTheDocument()
})

it('필터를 닫자마자 주소가 바뀌어도 새 주소를 지키고 뒤로 가기 한 번에 앞 화면으로 간다', async () => {
  press('필터')
  await settled()
  press('필터')
  await act(() => Promise.resolve())
  press('주소 바꾸기')
  await settled()
  expect(window.location.pathname).toBe('/detail/new')
  expect(screen.getByText('/detail/new')).toBeInTheDocument()
  await back()
  expect(screen.getByText('/list')).toBeInTheDocument()
})

it('닫은 창이 남긴 칸은 다시 여는 창이 쓰고, 앞으로 가기도 멈추지 않는다', async () => {
  for (const _ of [1, 2, 3]) {
    press('필터')
    await settled()
    press('필터')
    await settled()
  }
  await back()
  expect(screen.getByText('/list')).toBeInTheDocument()
  window.history.forward()
  await settled()
  expect(screen.getByText('/detail')).toBeInTheDocument()
  press('필터')
  await settled()
  await back()
  expect(screen.queryByText('필터 열림')).not.toBeInTheDocument()
  expect(screen.getByText('/detail')).toBeInTheDocument()
})

it('자기 주소가 있는 화면이 덮은 동안에는 뒤에 남은 창이 뒤로 가기를 받지 않는다', async () => {
  press('필터')
  await settled()
  over = true
  press('덮는 화면')
  await settled()
  expect(screen.getByText('/login')).toBeInTheDocument()
  over = false
  await back()
  expect(screen.getByText('/detail')).toBeInTheDocument()
  expect(screen.getByText('필터 열림')).toBeInTheDocument()
  // 덮은 화면이 닫힌 뒤에는 다시 받는다.
  await back()
  expect(screen.queryByText('필터 열림')).not.toBeInTheDocument()
  expect(screen.getByText('/detail')).toBeInTheDocument()
})

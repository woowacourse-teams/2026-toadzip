import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { getCurrentAdmin } from '../auth/api'
import { SessionNotice } from './SessionNotice'

vi.mock('../auth/api', () => ({ getCurrentAdmin: vi.fn() }))
afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })

it('창을 숨기면 대기 중인 초안을 저장하고 장시간 저장하지 않으면 로그인 확인을 안내한다', async () => {
  vi.useFakeTimers()
  const save = vi.fn(async () => {})
  render(<SessionNotice status={{ state: 'pending' }} save={save} />)
  vi.spyOn(document, 'hidden', 'get').mockReturnValue(true)
  fireEvent(document, new Event('visibilitychange'))
  expect(save).toHaveBeenCalledOnce()
  act(() => vi.advanceTimersByTime(20 * 60_000))
  expect(screen.getByRole('alert')).toHaveTextContent('만료')
  vi.mocked(getCurrentAdmin).mockRejectedValueOnce(new Error('expired'))
  await act(async () => fireEvent.click(screen.getByText('로그인 상태 확인')))
  expect(screen.getByRole('link', { name: '새 창에서 다시 로그인' })).toHaveAttribute('target', '_blank')
  expect(save).toHaveBeenCalledOnce()
})

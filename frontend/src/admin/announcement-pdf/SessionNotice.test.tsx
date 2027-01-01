import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { getCurrentAdmin } from '../auth/api'
import { SessionNotice } from './SessionNotice'

vi.mock('../auth/api', () => ({ getCurrentAdmin: vi.fn() }))
afterEach(() => { vi.restoreAllMocks() })

it('창을 숨기면 대기 중인 초안을 저장한다', () => {
  const save = vi.fn(async () => {})
  render(<SessionNotice status={{ state: 'pending' }} save={save} />)
  vi.spyOn(document, 'hidden', 'get').mockReturnValue(true)
  fireEvent(document, new Event('visibilitychange'))
  expect(save).toHaveBeenCalledOnce()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

it('임시저장에 실패하면 새 창 로그인을 안내하고, 로그인이 확인되면 다시 저장한다', async () => {
  const save = vi.fn(async () => {})
  render(<SessionNotice status={{ state: 'failed', message: '저장 실패' }} save={save} />)
  expect(screen.getByRole('link', { name: '새 창에서 다시 로그인' })).toHaveAttribute('target', '_blank')
  vi.mocked(getCurrentAdmin).mockRejectedValueOnce(new Error('expired'))
  await act(async () => fireEvent.click(screen.getByText('로그인 상태 확인')))
  expect(save).not.toHaveBeenCalled()
  vi.mocked(getCurrentAdmin).mockResolvedValueOnce({ loginIdentifier: 'admin', role: 'ADMIN' })
  await act(async () => fireEvent.click(screen.getByText('로그인 상태 확인')))
  expect(save).toHaveBeenCalledOnce()
})

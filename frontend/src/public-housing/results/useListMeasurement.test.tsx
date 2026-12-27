import { act, cleanup, fireEvent, render, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { captureProductEvent } from '../../analytics/productAnalytics'
import { useListMeasurement } from './useListMeasurement'
vi.mock('../../analytics/productAnalytics', () => ({ captureProductEvent: vi.fn(() => true), createAnalyticsId: () => crypto.randomUUID() }))
const capture = vi.mocked(captureProductEvent)
function Probe({ peek = false, detail = false }: { peek?: boolean; detail?: boolean }) {
  useListMeasurement(true, 'region_complex', 'test-key')
  return <><aside id="housing-list-page"><div id="housing-list-content" inert={peek} aria-hidden={peek}>
    <div data-testid="scroll" className="housing-results__scroll">목록</div>
  </div></aside>{detail && <dialog open className="housing-detail-layer" aria-modal="true" data-detail-visit-id="detail-1">상세</dialog>}</>
}
beforeEach(() => {
  capture.mockClear()
  vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('visible')
  vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockReturnValue({ x: 0, y: 0, width: 300, height: 300, top: 0, left: 0, right: 300, bottom: 300, toJSON: () => ({}) })
})
afterEach(() => { cleanup(); vi.restoreAllMocks() })
const count = (name: string) => capture.mock.calls.filter(([event]) => event === name).length
it('peek 또는 모바일 상세 뒤 목록은 세지 않고 실제로 다시 보이면 새 방문을 시작한다', async () => {
  const view = render(<Probe peek />)
  await act(async () => {})
  expect(count('list_opened')).toBe(0)
  view.rerender(<Probe />)
  await waitFor(() => expect(count('list_opened')).toBe(1))
  const first = document.getElementById('housing-list-page')?.dataset.listViewId
  view.rerender(<Probe detail />)
  await waitFor(() => expect(count('list_closed')).toBe(1))
  fireEvent.wheel(view.getByTestId('scroll')); fireEvent.scroll(view.getByTestId('scroll'))
  expect(count('list_scrolled')).toBe(0)
  view.rerender(<Probe />)
  await waitFor(() => expect(count('list_opened')).toBe(2))
  expect(document.getElementById('housing-list-page')?.dataset.listViewId).not.toBe(first)
})
it.each([[null, 'detail_return'], ['announcement_detail', 'announcement_detail']])('상세 옆에 열려 있던 목록은 상세를 닫고 다시 쓸 때 새 방문으로 세고 고른 길을 남긴다 (%s)', async (source, entryPoint) => {
  let prepare = (_source: string) => {}
  function Beside({ detail = false }: { detail?: boolean }) {
    prepare = useListMeasurement(true, 'announcement', 'test-key')
    return <><aside id="housing-list-page"><div id="housing-list-content"><div data-testid="scroll" className="housing-results__scroll">목록</div></div></aside>
      {detail && <aside className="housing-detail-layer" data-detail-visit-id="detail-1">상세</aside>}</>
  }
  const view = render(<Beside />)
  await waitFor(() => expect(count('list_opened')).toBe(1))
  view.rerender(<Beside detail />)
  await act(async () => {})
  if (source) prepare(source)
  view.rerender(<Beside />)
  await act(async () => {})
  expect(count('list_opened')).toBe(1)
  fireEvent.wheel(view.getByTestId('scroll'))
  expect(capture).toHaveBeenLastCalledWith('list_opened', expect.objectContaining({ entry_point: entryPoint }))
  expect(count('list_opened')).toBe(2)
})
it('프로그램 스크롤을 제외하고 사용자 스크롤은 목록 방문당 한 번만 수집한다', async () => {
  const view = render(<Probe />)
  await waitFor(() => expect(count('list_opened')).toBe(1))
  fireEvent.scroll(view.getByTestId('scroll'))
  expect(count('list_scrolled')).toBe(0)
  fireEvent.wheel(view.getByTestId('scroll')); fireEvent.scroll(view.getByTestId('scroll')); fireEvent.scroll(view.getByTestId('scroll'))
  expect(count('list_scrolled')).toBe(1)
})

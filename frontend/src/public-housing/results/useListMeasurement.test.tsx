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
// 모바일처럼 상세가 목록을 덮는다. 닫힌 상세는 내려가는 동안 복제본으로 잠깐 남는다(exitMotion).
function Covered({ detail, onPrepare }: { detail: 'none' | 'open' | 'leaving'; onPrepare?: (prepare: (source: string) => void) => void }) {
  const prepare = useListMeasurement(detail !== 'open', 'announcement', 'test-key')
  onPrepare?.(prepare)
  return <><aside id="housing-list-page"><div id="housing-list-content"><div data-testid="scroll" className="housing-results__scroll">목록</div></div></aside>
    {detail === 'open' && <div className="housing-detail-layer" data-detail-visit-id="detail-1">상세</div>}
    {detail === 'leaving' && <div className="housing-detail-layer" data-detail-visit-id="detail-1" data-leaving="">상세</div>}</>
}
it('모바일에서 상세를 닫고 돌아온 목록은 굴려도 한 번만 세고 상세에서 돌아왔다고 남긴다', async () => {
  const view = render(<Covered detail="none" />)
  await waitFor(() => expect(count('list_opened')).toBe(1))
  for (const detail of ['open', 'none', 'leaving', 'none'] as const) { view.rerender(<Covered detail={detail} />); await act(async () => {}) }
  expect(count('list_opened')).toBe(2)
  expect(capture).toHaveBeenLastCalledWith('list_opened', expect.objectContaining({ entry_point: 'detail_return' }))
  fireEvent.wheel(view.getByTestId('scroll')); fireEvent.scroll(view.getByTestId('scroll'))
  expect(count('list_opened')).toBe(2)
  expect(count('list_closed')).toBe(1)
  expect(count('list_scrolled')).toBe(1)
})
it('상세를 본 뒤 메뉴로 연 목록은 메뉴로 열었다고 남긴다', async () => {
  let prepare = (_source: string) => {}
  const keep = (next: typeof prepare) => { prepare = next }
  const view = render(<Covered detail="open" onPrepare={keep} />)
  await act(async () => {})
  prepare('navigation')
  view.rerender(<Covered detail="none" onPrepare={keep} />)
  await waitFor(() => expect(capture).toHaveBeenLastCalledWith('list_opened', expect.objectContaining({ entry_point: 'navigation' })))
})
it('상세가 옆에 열린 채 다른 탭에 다녀온 것은 상세에서 돌아왔다고 하지 않는다', async () => {
  const view = render(<Probe />)
  await waitFor(() => expect(count('list_opened')).toBe(1))
  const beside = document.createElement('aside')
  beside.className = 'housing-detail-layer'; beside.dataset.detailVisitId = 'detail-1'; view.container.append(beside)
  await act(async () => {})
  for (const state of ['hidden', 'visible'] as const) { vi.spyOn(document, 'visibilityState', 'get').mockReturnValue(state); fireEvent(document, new Event('visibilitychange')) }
  expect(count('list_opened')).toBe(2)
  expect(capture).toHaveBeenLastCalledWith('list_opened', expect.objectContaining({ entry_point: 'navigation' }))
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

import { expect, it, vi } from 'vitest'
import { revealResults } from './calendarScroll.ts'

/** 스크롤 상자의 위에서부터 잰 자리에 달력과 그 아래 첫 공고를 둔다. 한 주는 60px이고 고른 날짜는 셋째 주에 있다. */
function calendar({ height, monthTop }: { readonly height: number; readonly monthTop: number }) {
  document.body.innerHTML = `<div style="overflow-y: auto"><div><div><h3></h3></div><table><tbody>${[1, 2, 3, 4, 5].map((week) =>
    `<tr><td><button aria-pressed="${week === 3}"></button></td></tr>`).join('')}</tbody></table><section><h3></h3><ul><li></li></ul></section></div></div>`
  const at = (element: Element, top: number, size: number) => { element.getBoundingClientRect = () => new DOMRect(0, top, 0, size) }
  const scroller = document.body.firstElementChild as HTMLElement
  const root = scroller.firstElementChild as HTMLElement
  const weeks = monthTop + 80
  at(scroller, 0, height)
  at(root.querySelector('div')!, monthTop, 44)
  root.querySelectorAll('tr').forEach((row, index) => at(row, weeks + index * 60, 60))
  at(root.querySelector('section h3')!, weeks + 300, 50)
  at(root.querySelector('li')!, weeks + 350, 200)
  const scrollBy = vi.fn()
  scroller.scrollBy = scrollBy as typeof scroller.scrollBy
  return { root, scrolled: () => (scrollBy.mock.calls[0]?.[0] as ScrollToOptions | undefined)?.top }
}

it.each([
  ['첫 공고가 다 보이면 움직이지 않는다', 900, 100, undefined],
  ['첫 공고가 보일 만큼만 내린다', 700, 100, 30],
  ['첫 공고가 다 안 보여도 달 이름은 화면에 남긴다', 500, 100, 100],
  ['달 이름을 남기면 날짜 제목이 안 보이는 화면에서는 고른 날짜의 줄까지 내린다', 400, 100, 300],
])('%s', (_, height, monthTop, expected) => {
  const { root, scrolled } = calendar({ height, monthTop })
  revealResults(root)
  expect(scrolled()).toBe(expected)
})

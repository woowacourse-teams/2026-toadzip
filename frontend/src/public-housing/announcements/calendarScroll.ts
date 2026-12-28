/** 목록을 스크롤하는 상자. 스크롤하지 않는 화면이면 null */
function scrollerOf(element: HTMLElement): HTMLElement | null {
  for (let parent = element.parentElement; parent; parent = parent.parentElement) {
    if (/auto|scroll/.test(getComputedStyle(parent).overflowY)) return parent
  }
  return null
}

/** 내용이 짧아져도 지금 스크롤 위치를 지킬 수 있는 가장 작은 높이 */
export function heightKeepingScroll(root: HTMLElement): number {
  const scroller = scrollerOf(root)
  return scroller ? Math.max(0, Math.floor(scroller.getBoundingClientRect().bottom - root.getBoundingClientRect().top)) : 0
}

/**
 * 고른 날짜의 첫 공고가 화면 아래에 가려져 있으면 보일 만큼만 내린다. 달 이름은 화면에 남기고, 그러면 날짜 제목조차 안 보이는 낮은
 * 화면에서만 고른 날짜의 줄까지 내린다.
 */
export function revealResults(root: HTMLElement): void {
  const scroller = scrollerOf(root)
  const month = root.querySelector('h3')?.parentElement
  const title = root.querySelector('section h3')
  const card = root.querySelector('section li')
  const week = root.querySelector('[aria-pressed="true"]')?.closest('tr')
  if (!scroller || !month || !title || !card || !week) return
  const { top, bottom } = scroller.getBoundingClientRect()
  const visibleBottom = bottom - (Number.parseFloat(getComputedStyle(scroller).paddingBottom) || 0)
  const hidden = (element: Element) => element.getBoundingClientRect().bottom - visibleBottom
  const room = (element: Element) => element.getBoundingClientRect().top - top
  if (hidden(card) <= 0) return
  let distance = Math.min(hidden(card), room(month))
  if (hidden(title) > room(month)) {
    // 날짜 줄이 반쯤 잘리지 않게 한 주씩 내린다.
    distance = [...root.querySelectorAll('tbody tr')].map(room).find((above) => above >= hidden(card) && above <= room(week)) ?? room(week)
  }
  if (distance <= 0) return
  const still = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  scroller.scrollBy({ top: distance, behavior: still ? 'auto' : 'smooth' })
}

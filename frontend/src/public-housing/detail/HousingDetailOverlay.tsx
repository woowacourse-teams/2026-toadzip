import { useCallback, useLayoutEffect, useRef, type ReactNode } from 'react'
import { leaveAsPanel, leaveAsPage, pullPageAway } from '../../design-system/exitMotion'
import { takeDetailRise } from './detailRise'
import { useVerticalDrag } from '../../design-system/useVerticalDrag'

// 다른 상세로 바뀔 때는 패널이 열린 채 내용만 바뀐 것으로 보여야 하므로, 방금 닫힌 상세가 있으면 등장 효과를 뺀다.
const REPLACED_WITHIN_MS = 60
let lastClosed: { readonly element: HTMLElement; readonly at: number } | null = null

export function HousingDetailOverlay({ label, mobile, onClose, onPullDown = onClose, children }: {
  readonly label: string
  readonly mobile: boolean
  readonly onClose: () => void
  /** 모바일에서 머리글을 아래로 끌었을 때. 정하지 않으면 닫는다. */
  readonly onPullDown?: () => void
  readonly children: ReactNode
}) {
  const page = useRef<HTMLDivElement>(null)
  const attach = useCallback((element: HTMLDivElement) => {
    page.current = element
    // 같은 화면을 떼었다 다시 붙인 것은 바뀐 것이 아니다.
    if (lastClosed && lastClosed.element !== element && performance.now() - lastClosed.at < REPLACED_WITHIN_MS) element.dataset.replaced = ''
    const rise = takeDetailRise()
    if (rise !== null) element.style.setProperty('--detail-rise', `${rise}px`)
    const leave = (mobile ? leaveAsPage : leaveAsPanel)(element)
    return () => {
      page.current = null
      lastClosed = { element, at: performance.now() }
      leave?.()
    }
  }, [mobile])

  const dragHandlers = useVerticalDrag({
    canStart: (target) => target.closest('header') !== null,
    follow: (distance) => Math.max(0, distance),
    onRelease: (direction, speed) => {
      if (direction === 'down' && page.current) pullPageAway(page.current, speed, onPullDown)
      return direction === 'down'
    },
  })

  useLayoutEffect(() => {
    const element = page.current
    if (!mobile || !element) return
    // Keep the map mounted; portalled attachment dialogs stay outside these branches.
    const root = element.closest('.app-shell') ?? element.closest('.housing-explorer')
    const background = new Map<HTMLElement, { inert: boolean; hidden: string | null }>()
    function isolateBackground() {
      for (let branch: HTMLElement | null = element; root && branch && branch !== root; branch = branch.parentElement) {
        for (const sibling of branch.parentElement?.children ?? []) {
          if (sibling === branch || !(sibling instanceof HTMLElement) || background.has(sibling)) continue
          background.set(sibling, { inert: sibling.inert, hidden: sibling.getAttribute('aria-hidden') })
          sibling.inert = true
          sibling.setAttribute('aria-hidden', 'true')
        }
      }
    }
    isolateBackground()
    const observer = new MutationObserver(isolateBackground)
    for (let branch: HTMLElement | null = element; root && branch && branch !== root; branch = branch.parentElement) {
      if (branch.parentElement) observer.observe(branch.parentElement, { childList: true })
    }
    return () => {
      observer.disconnect()
      for (const [sibling, entry] of background) {
        sibling.inert = entry.inert
        if (entry.hidden === null) sibling.removeAttribute('aria-hidden')
        else sibling.setAttribute('aria-hidden', entry.hidden)
      }
    }
  }, [mobile])

  return <div ref={attach} className="housing-detail-layer" role={mobile ? 'region' : 'dialog'}
    aria-label={mobile ? `${label} 페이지` : label} data-mobile-page={mobile || undefined}
    {...(mobile ? dragHandlers : {})}
    onKeyDown={(event) => {
      if (event.key !== 'Escape' || event.defaultPrevented
        || !(event.target instanceof Node) || !event.currentTarget.contains(event.target)) return
      event.preventDefault()
      event.stopPropagation()
      onClose()
    }}>
    {mobile && <span className="housing-detail-grip" aria-hidden="true" />}
    {children}
  </div>
}

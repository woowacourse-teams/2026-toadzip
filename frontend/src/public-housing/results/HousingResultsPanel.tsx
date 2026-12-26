import { captureProductEvent } from '../../analytics/productAnalytics'
import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type PointerEvent, type ReactNode } from 'react'
import { useMobileViewport } from '../../design-system/useMobileViewport'
import { Icon } from '../../design-system/components/Icon'

/** 시트가 다 내려갈 때까지의 시간. index.css의 시트 움직임(220ms)보다 조금 길다. */
const SHEET_LEAVE_MS = 260
const HALF_HEIGHT = 50
const MIN_HEIGHT = 25
const DISMISS_HEIGHT = 15
const DRAG_THRESHOLD = 12
/** 손을 떼기 직전 이 시간 동안의 빠르기로 휙 밀었는지 본다. */
const FLICK_WINDOW_MS = 100
const FLICK_MIN_MS = 24
const FLICK_SPEED = 0.5

interface Props {
  readonly initialMobileHeightPercent?: 38 | 50
  readonly headerActions?: ReactNode
  /** 모바일에서 지도 위 시트가 아니라 검색창 아래 한 화면으로 보인다. */
  readonly mobilePage?: boolean
  /** 내용이 자기 제목 줄을 가지고 있어 제목을 눈에 보이지 않게 둔다. */
  readonly headerless?: boolean
  readonly visible: boolean
  readonly title: ReactNode
  readonly onCollapse: () => void
  readonly children: ReactNode
}

export function HousingResultsPanel({ visible, title, onCollapse, children, initialMobileHeightPercent = 50, headerActions, mobilePage = false, headerless = false }: Props) {
  const mobileViewport = useMobileViewport()
  // 한 화면으로 보일 때는 높이를 끌어 바꾸지 않는다.
  const page = mobileViewport && mobilePage
  const mobile = mobileViewport && !mobilePage
  const panel = useRef<HTMLElement>(null)
  const [viewport, setViewport] = useState(readViewport)
  const compact = mobile && viewport.landscape && viewport.short
  const heightMode = viewport.landscape ? 'landscape' : 'portrait'
  const [heightsByMode, setHeightsByMode] = useState<{ portrait: number; landscape: number | null }>({ portrait: initialMobileHeightPercent, landscape: null })
  const heightPercent = heightsByMode[heightMode] ?? (compact ? 100 : initialMobileHeightPercent)
  const setHeightPercent = (height: number) => setHeightsByMode(previous => ({ ...previous, [heightMode]: height }))

  useEffect(() => {
    const update = () => setViewport(readViewport())
    window.addEventListener('resize', update)
    return () => window.removeEventListener('resize', update)
  }, [])
  // 지역을 풀면 내용이 먼저 비워진다. 시트가 다 내려갈 때까지는 보이던 내용을 그대로 둔다.
  const content = { title, headerActions, children }
  const lastVisible = useRef(content)
  const [wasVisible, setWasVisible] = useState(visible)
  const [leaving, setLeaving] = useState(false)
  if (wasVisible !== visible) {
    setWasVisible(visible)
    setLeaving(!visible && mobile)
  }
  useLayoutEffect(() => { if (visible) lastVisible.current = content })
  useEffect(() => {
    if (!leaving) return
    const timer = window.setTimeout(() => setLeaving(false), SHEET_LEAVE_MS)
    return () => window.clearTimeout(timer)
  }, [leaving])
  const shownContent = leaving && !visible ? lastVisible.current : content
  const [dragHeight, setDragHeight] = useState<number | null>(null)
  const [searchCovered, setSearchCovered] = useState(false)
  const resetOnOpen = useRef(false)
  // 한 화면으로 보이는 동안에는 시트 높이를 쓰지 않으므로, 끌어 둔 높이도 그대로 둔다.
  const [appliedInitialHeight, setAppliedInitialHeight] = useState(initialMobileHeightPercent)
  if (!page && appliedInitialHeight !== initialMobileHeightPercent) {
    setAppliedInitialHeight(initialMobileHeightPercent)
    setHeightsByMode({ portrait: initialMobileHeightPercent, landscape: compact ? 100 : null })
  }
  const drag = useRef<{ pointerId: number; y: number; height: number; min: number; dismiss: number; max: number; recent: { y: number; at: number }[] } | null>(null)

  // 한 화면이던 판이 시트로 바뀔 때는 앞 모습에서 이어 움직이지 않는다. 보이던 판은 그 자리에서 바뀌고, 숨어 있던 판은 바닥에서 올라온다.
  const shown = useRef({ page, visible })
  useLayoutEffect(() => {
    const before = shown.current
    shown.current = { page, visible }
    const element = panel.current
    if (!element || !before.page || page || !mobile) return
    element.style.transition = 'none'
    if (!before.visible) element.style.transform = 'translateY(100%)'
    element.getBoundingClientRect()
    element.style.transition = ''
    element.style.transform = ''
  }, [page, visible, mobile])

  useLayoutEffect(() => {
    if (visible && !page && resetOnOpen.current) {
      resetOnOpen.current = false
      setHeightsByMode({ portrait: initialMobileHeightPercent, landscape: compact ? 100 : null })
    }
    // A drag started before rotation has coordinates from the previous layout.
    drag.current = null
    setDragHeight(null)
  }, [visible, page, mobile, compact, heightMode, initialMobileHeightPercent])

  useLayoutEffect(() => {
    const search = panel.current?.parentElement?.querySelector('.housing-search-overlay')
    if (!mobile || !visible || !search) {
      setSearchCovered(false)
      return
    }
    const updateCoverage = () => {
      const heights = readHeights()
      if (heights) setSearchCovered(coversSearch(Math.min(dragHeight ?? window.innerHeight * heightPercent / 100, heights.max)))
    }
    updateCoverage()
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(updateCoverage)
    observer?.observe(search)
    window.addEventListener('resize', updateCoverage)
    return () => {
      observer?.disconnect()
      window.removeEventListener('resize', updateCoverage)
    }
  }, [mobile, visible, heightPercent, dragHeight])

  /** 이 높이로 펴면 지도 위 검색창에 걸리는지 */
  function coversSearch(height: number) {
    const search = panel.current?.parentElement?.querySelector('.housing-search-overlay')
    if (!panel.current || !search) return false
    const bottom = Number.parseFloat(getComputedStyle(panel.current).bottom) || 0
    return window.innerHeight - bottom - height < search.getBoundingClientRect().bottom
  }

  /** 검색창 아래 필터 줄을 반쯤 가린 채 멈추지 않게, 줄 바로 아래나 끝까지 중 가까운 쪽을 고른다. */
  function clearOfFilters(height: number, max: number) {
    // PC와 모바일의 줄이 함께 있고 한쪽은 숨어 있다.
    const toolbars = panel.current?.closest('.housing-explorer')?.querySelectorAll('.housing-map-filter [role="toolbar"]') ?? []
    const filters = [...toolbars].map((toolbar) => toolbar.getBoundingClientRect()).find((box) => box.height > 0)
    if (!panel.current || !filters) return height
    const bottom = Number.parseFloat(getComputedStyle(panel.current).bottom) || 0
    const below = window.innerHeight - bottom - filters.bottom - 8
    if (height <= below) return height
    return height - below < max - height ? below : max
  }

  function readHeights() {
    if (!panel.current) return null
    const style = getComputedStyle(panel.current)
    const bottom = Number.parseFloat(style.bottom) || 0
    const max = Number.parseFloat(style.maxHeight) || window.innerHeight - bottom - 8
    const min = Math.min(window.innerHeight * MIN_HEIGHT / 100, max)
    return {
      height: panel.current.getBoundingClientRect().height,
      min,
      dismiss: min * DISMISS_HEIGHT / MIN_HEIGHT,
      max,
    }
  }

  function changeHeight(next: number, method: 'drag' | 'keyboard') {
    if (next === heightPercent) return
    const label = (height: number) => height === HALF_HEIGHT ? 'half' : height === 100 ? 'full' : 'custom'
    captureProductEvent('results_panel_snap_changed', {
      from_snap: label(heightPercent), to_snap: label(next), method,
      list_view_id: panel.current?.dataset.listViewId ?? 'unavailable',
    })
    setHeightPercent(next)
  }

  function dismiss() {
    resetOnOpen.current = true
    onCollapse()
  }

  function startDrag(event: PointerEvent<HTMLDivElement>) {
    if (!mobile || !visible || !event.isPrimary || event.button !== 0
      || (event.target instanceof Element && event.target.closest('button'))) return
    const heights = readHeights()
    if (!heights) return
    drag.current = { pointerId: event.pointerId, y: event.clientY, ...heights, recent: [{ y: event.clientY, at: event.timeStamp }] }
    event.currentTarget.setPointerCapture(event.pointerId)
  }

  function moveDrag(event: PointerEvent<HTMLDivElement>) {
    const current = drag.current
    if (!current || current.pointerId !== event.pointerId) return
    current.recent = [...current.recent.filter(({ at }) => event.timeStamp - at <= FLICK_WINDOW_MS), { y: event.clientY, at: event.timeStamp }]
    setDragHeight(Math.max(0, Math.min(current.max, current.height + current.y - event.clientY)))
  }

  function endDrag(event: PointerEvent<HTMLDivElement>, cancelled = false) {
    const current = drag.current
    if (!current || current.pointerId !== event.pointerId) return
    drag.current = null
    setDragHeight(null)
    const delta = current.y - event.clientY
    if (cancelled || Math.abs(delta) < DRAG_THRESHOLD) return
    const height = Math.max(0, Math.min(current.max, current.height + delta))
    const flick = flickDirection(current.recent, event)
    const initial = window.innerHeight * initialMobileHeightPercent / 100
    if (flick === 'up') {
      changeHeight(100, 'drag')
    } else if (flick === 'down' && height > initial) {
      changeHeight(initialMobileHeightPercent, 'drag')
    } else if (flick === 'down' || height <= current.dismiss) {
      // Close from the release height instead of jumping back up first.
      setHeightPercent(height / window.innerHeight * 100)
      dismiss()
    } else {
      const rest = clearOfFilters(Math.max(current.min, height), current.max)
      changeHeight(rest >= current.max ? 100 : rest / window.innerHeight * 100, 'drag')
    }
  }

  return (
    <aside ref={panel} className="housing-results" id="housing-list-page" aria-label="공공임대주택 검색 결과"
      aria-hidden={!visible} inert={!visible} data-mobile={mobile || undefined}
      data-page={page || undefined} data-headerless={headerless || undefined}
      data-search-covered={searchCovered || undefined}
      data-dragging={dragHeight !== null || undefined}
      style={mobile ? {
        '--sheet-height': `${heightPercent}dvh`,
        ...(dragHeight !== null ? { '--sheet-drag-height': `${dragHeight}px` } : {}),
      } as CSSProperties : undefined}>
      <div className="housing-results__sheet-top"
        onPointerDown={startDrag} onPointerMove={moveDrag} onPointerUp={(event) => endDrag(event)}
        onPointerCancel={(event) => endDrag(event, true)} onLostPointerCapture={(event) => endDrag(event, true)}>
        {mobile && <div className="housing-results__sheet-handle" role="slider" tabIndex={0}
          aria-label="목록 높이" aria-orientation="vertical" aria-valuemin={0} aria-valuemax={100}
          aria-valuenow={heightPercent}
          aria-valuetext={heightPercent === HALF_HEIGHT ? '절반 펼침' : heightPercent === 100 ? '크게 펼침' : `화면 높이의 ${Math.round(heightPercent)}%`}
          onKeyDown={(event) => {
            if (!['ArrowUp', 'ArrowDown', 'Home', 'End', 'Enter', ' ', 'Escape'].includes(event.key)) return
            event.preventDefault()
            if (event.key === 'Escape' || event.key === 'Home') dismiss()
            else if (event.key === 'End') changeHeight(100, 'keyboard')
            else if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
              const heights = readHeights()
              if (!heights) return
              const next = heights.height + window.innerHeight * (event.key === 'ArrowUp' ? 0.1 : -0.1)
              if (next <= heights.dismiss) dismiss()
              else changeHeight(next >= heights.max ? 100 : Math.max(heights.min, next) / window.innerHeight * 100, 'keyboard')
            } else changeHeight(heightPercent === 100 ? initialMobileHeightPercent : 100, 'keyboard')
          }}><span aria-hidden="true" /></div>}
        <header className="housing-results__page-header">
          <h2>{shownContent.title}</h2>
          {shownContent.headerActions}
          {!page && <button type="button" className="housing-results__collapse" aria-label="목록 접기"
            aria-controls="housing-list-content" aria-expanded={visible} onClick={dismiss}>
            <Icon name="left" />
          </button>}
        </header>
      </div>
      <div className="housing-results__content" id="housing-list-content">
        {shownContent.children}
      </div>
    </aside>
  )
}

/** 손을 떼기 직전에 빠르게 민 방향. 천천히 끌었거나 멈췄다 놓으면 null */
function flickDirection(recent: readonly { y: number; at: number }[], { clientY, timeStamp }: { clientY: number; timeStamp: number }) {
  const from = recent.find(({ at }) => timeStamp - at <= FLICK_WINDOW_MS)
  if (!from || timeStamp - from.at < FLICK_MIN_MS) return null
  const speed = (from.y - clientY) / (timeStamp - from.at)
  return Math.abs(speed) < FLICK_SPEED ? null : speed > 0 ? 'up' : 'down'
}

// Matches the compact mobile CSS query; resize also covers the on-screen keyboard.
function readViewport() {
  return { landscape: window.innerWidth > window.innerHeight, short: window.innerHeight <= 500 }
}

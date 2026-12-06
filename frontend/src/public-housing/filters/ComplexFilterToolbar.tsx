import { isMobileViewport } from '../../design-system/useMobileViewport'
import { useFilterMeasurement } from './useFilterMeasurement'
import { createPortal } from 'react-dom'
import { IconButton } from '../../design-system/components/IconButton'
import {
  type CSSProperties,
  Fragment,
  type FormEvent,
  type KeyboardEvent as ReactKeyboardEvent,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from 'react'
import {
  type PublicHousingRegionRepository,
  publicHousingRegionRepository,
} from '../../housing/publicHousingRegionRepository.ts'
import type { ComplexSearchFilters } from '../../housing/publicHousingRepository.ts'
import { provinceNameForRegionCode } from '../../housing/publicHousingRegion.ts'
import { AllFilterFields, ComplexFilterFields } from './ComplexFilterFields.tsx'
import {
  topicDraftFromForm, replaceTopic, topicRangeError,
} from './searchFilterForm.ts'
import {
  type DesktopFilterTopic, type FilterTopic, type ToolbarTopic,
  ALL_FILTER_TOPICS, DESKTOP_PRIMARY_TOPICS, RECRUITING_APPLICATION_STATUSES,
  MOBILE_PRIMARY_TOPICS, MOBILE_SHEET_TOPICS, POPOVER_WIDTHS, TOPICS, TOPIC_KEYS,
  desktopTopicFor, desktopTopicLabel,
} from './complexFilterTopics.ts'
import { topicSummary } from './complexFilterPresentation.ts'
import { searchFiltersSignature } from './searchFilterLocation.ts'
import styles from './ComplexFilterToolbar.module.css'

export interface ComplexFilterToolbarProps {
  readonly filters: ComplexSearchFilters
  readonly onApply: (filters: ComplexSearchFilters) => void
  readonly regionRepository?: PublicHousingRegionRepository
  readonly resultCountLabel?: string
}

export function ComplexFilterToolbar({
  filters,
  onApply,
  regionRepository = publicHousingRegionRepository,
}: ComplexFilterToolbarProps) {
  const filtersSignature = searchFiltersSignature(filters)
  const [openTopic, setOpenTopic] = useState<DesktopFilterTopic | null>(null)
  const [desktopInitialFilters, setDesktopInitialFilters] = useState(filters)
  const [desktopFormRevision, setDesktopFormRevision] = useState(0)
  const [mobileSheetOpen, setMobileSheetOpen] = useState(false)
  const [mobileDraftFilters, setMobileDraftFilters] = useState(filters)
  const [mobileFormRevision, setMobileFormRevision] = useState(0)
  const [mobileInitialTopic, setMobileInitialTopic] =
    useState<DesktopFilterTopic | null>(null)
  const [rovingTopic, setRovingTopic] =
    useState<ToolbarTopic>('all')
  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const [popoverPlacement, setPopoverPlacement] = useState<{
    readonly anchorX: number
    readonly left: number
    readonly top: number
    readonly width: number
  }>({
    anchorX: 0,
    left: 0,
    top: 0,
    width: POPOVER_WIDTHS.region,
  })
  const [resolvedRegionSummary, setResolvedRegionSummary] = useState<{
    readonly label: string
    readonly regionCode: string
  } | null>(null)
  const rootRef = useRef<HTMLElement>(null)
  const desktopFormRef = useRef<HTMLFormElement>(null)
  const desktopResetRef = useRef<HTMLButtonElement>(null)
  const desktopResetFocusPendingRef = useRef(false)
  const previousFiltersSignatureRef = useRef(filtersSignature)
  const pendingAppliedFiltersRef = useRef<ComplexSearchFilters[]>([])
  const mobileFormRef = useRef<HTMLFormElement>(null)
  const mobileSheetRef = useRef<HTMLElement>(null)
  const measurement = useFilterMeasurement('complex', mobileSheetOpen ? mobileInitialTopic : openTopic,
    mobileSheetOpen ? 'mobile' : 'desktop', mobileSheetOpen ? mobileSheetRef : rootRef, filters)
  const mobileSheetBodyRef = useRef<HTMLDivElement>(null)
  const mobileCloseRef = useRef<HTMLButtonElement>(null)
  const mobileResetRef = useRef<HTMLButtonElement>(null)
  const mobileResetFocusPendingRef = useRef(false)
  const mobileTriggerRef = useRef<HTMLButtonElement | null>(null)
  const triggerRefs = useRef<
    Partial<Record<ToolbarTopic, HTMLButtonElement>>
  >({})

  useEffect(() => {
    if (previousFiltersSignatureRef.current === filtersSignature) return
    previousFiltersSignatureRef.current = filtersSignature
    const appliedIndex = pendingAppliedFiltersRef.current.findIndex(
      pending => searchFiltersSignature(pending) === filtersSignature,
    )
    if (appliedIndex >= 0) {
      pendingAppliedFiltersRef.current.splice(0, appliedIndex + 1)
      return
    }
    pendingAppliedFiltersRef.current = []
    if (openTopic !== null) {
      setOpenTopic(null)
      setErrorMessage(null)
    }
    if (mobileSheetOpen) {
      setMobileSheetOpen(false)
      setMobileInitialTopic(null)
      setErrorMessage(null)
      mobileTriggerRef.current?.focus()
    }
  }, [filtersSignature, openTopic, mobileSheetOpen])

  useEffect(() => {
    if (openTopic === null) {
      return
    }

    const closeFromOutside = (event: PointerEvent) => {
      if (
        event.target instanceof Node
        && !rootRef.current?.contains(event.target)
      ) {
        measurement.reason('outside')
        setOpenTopic(null)
        setErrorMessage(null)
      }
    }
    const closeFromEscape = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') {
        return
      }
      event.preventDefault()
      const trigger = triggerRefs.current[openTopic]
      measurement.reason('escape')
      setOpenTopic(null)
      setErrorMessage(null)
      trigger?.focus()
    }

    document.addEventListener('pointerdown', closeFromOutside, true)
    document.addEventListener('keydown', closeFromEscape)
    return () => {
      document.removeEventListener('pointerdown', closeFromOutside, true)
      document.removeEventListener('keydown', closeFromEscape)
    }
  }, [openTopic, measurement])

  useEffect(() => {
    if (!mobileSheetOpen) {
      return
    }
    const opener = mobileTriggerRef.current
    const html = document.documentElement
    const body = document.body
    const previousHtmlOverflow = html.style.overflow
    const previousBodyOverflow = body.style.overflow
    const close = () => {
      measurement.reason('escape')
      setMobileSheetOpen(false)
      setMobileInitialTopic(null)
      setErrorMessage(null)
      opener?.focus()
    }
    const closeAtDesktopBreakpoint = () => {
      if (isMobileViewport()) {
        return
      }
      measurement.reason('breakpoint')
      const desktopTopic = desktopTopicFor(mobileInitialTopic)
      setMobileSheetOpen(false)
      setMobileInitialTopic(null)
      setErrorMessage(null)
      window.requestAnimationFrame(() => {
        const trigger = triggerRefs.current[desktopTopic]
        const visibleTrigger = trigger && window.getComputedStyle(trigger).display !== 'none'
          ? trigger : triggerRefs.current.all
        visibleTrigger?.focus()
      })
    }
    const handleKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.preventDefault()
        event.stopPropagation()
        close()
        return
      }
      if (event.key !== 'Tab' || mobileSheetRef.current === null) {
        return
      }
      const focusable = focusableElements(mobileSheetRef.current)
      const first = focusable[0]
      const last = focusable.at(-1)
      if (first === undefined || last === undefined) {
        return
      }
      if (event.shiftKey && document.activeElement === first) {
        event.preventDefault()
        last.focus()
      } else if (!event.shiftKey && document.activeElement === last) {
        event.preventDefault()
        first.focus()
      }
    }

    const touchInput = window.matchMedia?.('(hover: none) and (pointer: coarse)')
    touchInput?.addEventListener?.('change', closeAtDesktopBreakpoint)
    document.addEventListener('keydown', handleKeyDown, true)
    window.addEventListener('resize', closeAtDesktopBreakpoint)
    html.style.overflow = 'hidden'
    body.style.overflow = 'hidden'
    mobileCloseRef.current?.focus()
    if (mobileInitialTopic !== null) {
      const scrollContainer = mobileSheetBodyRef.current
      const target = mobileSheetRef.current?.querySelector<HTMLElement>(
        `[data-mobile-topic="${mobileInitialTopic}"]`,
      )
      if (scrollContainer !== null && target !== null && target !== undefined) {
        const containerTop = scrollContainer.getBoundingClientRect().top
        const targetTop = target.getBoundingClientRect().top
        scrollContainer.scrollTop += targetTop - containerTop - 12
      }
    }
    return () => {
      touchInput?.removeEventListener?.('change', closeAtDesktopBreakpoint)
      document.removeEventListener('keydown', handleKeyDown, true)
      window.removeEventListener('resize', closeAtDesktopBreakpoint)
      html.style.overflow = previousHtmlOverflow
      body.style.overflow = previousBodyOverflow
    }
  }, [mobileInitialTopic, mobileSheetOpen, measurement])

  useLayoutEffect(() => {
    if (!mobileSheetOpen || !mobileResetFocusPendingRef.current) {
      return
    }
    mobileResetFocusPendingRef.current = false
    mobileResetRef.current?.focus()
  }, [mobileFormRevision, mobileSheetOpen])

  useLayoutEffect(() => {
    if (!desktopResetFocusPendingRef.current) return
    desktopResetFocusPendingRef.current = false
    desktopResetRef.current?.focus()
  }, [desktopFormRevision])

  useLayoutEffect(() => {
    const root = rootRef.current
    if (!root) return
    const keepVisibleFocus = () => {
      const trigger = triggerRefs.current[rovingTopic]
      if (trigger && window.getComputedStyle(trigger).display === 'none') {
        setRovingTopic('all')
        if (document.activeElement === trigger) triggerRefs.current.all?.focus()
      }
      const openTrigger = openTopic === null ? null : triggerRefs.current[openTopic]
      if (openTrigger && window.getComputedStyle(openTrigger).display === 'none') {
        const focusInPopover = desktopFormRef.current?.contains(document.activeElement)
        setOpenTopic(null)
        setErrorMessage(null)
        if (focusInPopover) triggerRefs.current.all?.focus()
      }
    }
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(keepVisibleFocus)
    observer?.observe(root)
    return () => observer?.disconnect()
  }, [openTopic, rovingTopic])

  useLayoutEffect(() => {
    if (openTopic === null) {
      return
    }
    const root = rootRef.current
    const trigger = triggerRefs.current[openTopic]
    if (root === null || trigger === undefined) {
      return
    }

    const updateAnchor = () => {
      const rootRect = root.getBoundingClientRect()
      const triggerRect = trigger.getBoundingClientRect()
      const triggerCenter = triggerRect.left - rootRect.left
        + (triggerRect.width / 2)
      const requestedWidth = POPOVER_WIDTHS[openTopic]
      const availableWidth = rootRect.width > 0
        ? rootRect.width
        : requestedWidth
      const anchorX = Math.max(0, Math.min(triggerCenter, availableWidth))
      const width = Math.min(
        Math.max(280, Math.min(420, requestedWidth)),
        availableWidth,
      )
      const triggerLeft = triggerRect.left - rootRect.left
      const left = Math.max(
        0,
        Math.min(triggerLeft, availableWidth - width),
      )
      const top = Math.max(0, triggerRect.bottom - rootRect.top + 8)
      setPopoverPlacement({ anchorX, left, top, width })
    }

    updateAnchor()
    const observer = typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(updateAnchor)
    observer?.observe(root)
    window.addEventListener('resize', updateAnchor)
    return () => {
      window.removeEventListener('resize', updateAnchor)
      observer?.disconnect()
    }
    // 선택값으로 버튼이 이동해도 열린 창은 유지하고, 다시 열 때 위치를 맞춘다.
  }, [openTopic])

  useEffect(() => {
    const regionCode = filters.regionCode
    if (regionCode?.length !== 5 && regionCode?.length !== 10) {
      return
    }
    const provinceName = provinceNameForRegionCode(regionCode)
    if (provinceName === null) {
      return
    }
    const controller = new AbortController()
    let active = true
    regionRepository.search(provinceName, controller.signal)
      .then((regions) => {
        const selectedRegion = regions.find(
          (region) => region.regionCode === regionCode,
        )
        if (active && selectedRegion !== undefined) {
          setResolvedRegionSummary({
            label: selectedRegion.displayName,
            regionCode,
          })
        }
      })
      .catch(() => undefined)
    return () => {
      active = false
      controller.abort()
    }
  }, [filters.regionCode, regionRepository])

  function moveToolbarFocus(event: ReactKeyboardEvent<HTMLDivElement>) {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) {
      return
    }
    const visibleTopics = DESKTOP_PRIMARY_TOPICS.filter(([topic]) => {
      const trigger = triggerRefs.current[topic]
      return trigger && window.getComputedStyle(trigger).display !== 'none'
    })
    const currentIndex = visibleTopics.findIndex(
      ([topic]) => triggerRefs.current[topic] === event.target,
    )
    if (currentIndex < 0) {
      return
    }
    event.preventDefault()
    const lastIndex = visibleTopics.length - 1
    const nextIndex = event.key === 'Home'
      ? 0
      : event.key === 'End'
        ? lastIndex
        : event.key === 'ArrowRight'
          ? (currentIndex + 1) % visibleTopics.length
          : (currentIndex - 1 + visibleTopics.length) % visibleTopics.length
    const nextTopic = visibleTopics[nextIndex][0]
    setRovingTopic(nextTopic)
    triggerRefs.current[nextTopic]?.focus()
  }

  function openMobileSheet(
    topic: DesktopFilterTopic | null,
    trigger: HTMLButtonElement,
  ) {
    mobileTriggerRef.current = trigger
    setOpenTopic(null)
    setErrorMessage(null)
    setMobileDraftFilters(filters)
    setMobileFormRevision((current) => current + 1)
    setMobileInitialTopic(topic)
    setMobileSheetOpen(true)
  }

  function closeMobileSheet(reason: 'close_button' | 'outside' = 'close_button') {
    measurement.reason(reason)
    const opener = mobileTriggerRef.current
    setMobileSheetOpen(false)
    setMobileInitialTopic(null)
    setErrorMessage(null)
    opener?.focus()
  }

  function resetMobileSheet() {
    if (mobileInitialTopic === null) return
    const next = mobileInitialTopic === 'all'
      ? {}
      : replaceTopic(latestAppliedFilters(), mobileInitialTopic, {})
    measurement.reset(mobileInitialTopic === 'all' ? 'all' : 'topic', 'applied')
    setErrorMessage(null)
    mobileResetFocusPendingRef.current = true
    setMobileDraftFilters(next)
    setMobileFormRevision((current) => current + 1)
    applyImmediately(next, 'reset')
  }

  function applyQuickFilter(rangeValues: Readonly<Record<string, number | null>> = {}) {
    if (openTopic === null || openTopic === 'all') return
    applyImmediateTopic(desktopFormRef.current, openTopic, rangeValues)
  }

  function resetRegionDescendants(regionCode: string) {
    applyImmediately(replaceTopic(latestAppliedFilters(), 'region', regionCode ? { regionCode } : {}))
  }

  function changeFilter(event: FormEvent<HTMLFormElement>) {
    const target = event.target
    if (!(target instanceof HTMLInputElement || target instanceof HTMLSelectElement)) return
    if (target instanceof HTMLInputElement && target.type === 'range') return
    const topic = ['provinceCode', 'districtCode', 'neighborhoodCode'].includes(target.name)
      ? 'region'
      : TOPICS.find(([candidate]) => TOPIC_KEYS[candidate].some((key) => key === target.name))?.[0]
    if (topic !== undefined) applyImmediateTopic(event.currentTarget, topic, {}, target.name)
  }

  function applyImmediateTopic(
    form: HTMLFormElement | null,
    topic: FilterTopic,
    rangeValues: Readonly<Record<string, number | null>> = {},
    changedField?: string,
  ) {
    if (form === null) return
    const data = new FormData(form)
    // Child controls have not committed their dependent state when the form receives change.
    if (changedField === 'provinceCode') data.set('districtCode', '')
    if (changedField === 'provinceCode' || changedField === 'districtCode') data.set('neighborhoodCode', '')
    Object.entries(rangeValues).forEach(([key, value]) => data.set(key, value === null ? '' : String(value)))
    const draft = topicDraftFromForm(topic, data)
    const rangeError = topicRangeError(topic, draft)
    const allOpen = openTopic === 'all' || (mobileSheetOpen && mobileInitialTopic === 'all')
    setErrorMessage(allOpen ? topicRangeError('builtYear', topicDraftFromForm('builtYear', data)) : rangeError)
    if (rangeError !== null) return
    applyImmediately(replaceTopic(latestAppliedFilters(), topic, draft))
  }

  function latestAppliedFilters() {
    return pendingAppliedFiltersRef.current.at(-1) ?? filters
  }

  function applyImmediately(next: ComplexSearchFilters, mode: 'immediate' | 'reset' = 'immediate') {
    if (openTopic !== null && openTopic !== 'all') setDesktopInitialFilters(next)
    measurement.apply(next, mode)
    const nextSignature = searchFiltersSignature(next)
    if (nextSignature === searchFiltersSignature(latestAppliedFilters())) return
    // Router transitions can commit an earlier edit after the next interaction.
    pendingAppliedFiltersRef.current.push(next)
    onApply(next)
  }

  function resetDesktopFilters() {
    if (openTopic === null) return
    const next = openTopic === 'all' ? {} : replaceTopic(latestAppliedFilters(), openTopic, {})
    measurement.reset(openTopic === 'all' ? 'all' : 'topic', 'applied')
    setErrorMessage(null)
    setDesktopInitialFilters(next)
    desktopResetFocusPendingRef.current = true
    setDesktopFormRevision((current) => current + 1)
    applyImmediately(next, 'reset')
  }

  const openLabel = desktopTopicLabel(openTopic)
  const headingId = openTopic === null
    ? undefined
    : `complex-${openTopic}-filter-heading`
  const resolvedRegionName = resolvedRegionSummary !== null
    && resolvedRegionSummary.regionCode === filters.regionCode
    ? resolvedRegionSummary.label
    : null
  const recruiting = RECRUITING_APPLICATION_STATUSES.every((status) => filters.applicationStatuses?.includes(status))
    && filters.applicationStatuses?.length === RECRUITING_APPLICATION_STATUSES.length
  const appliedFilterCount = Number(recruiting) + TOPICS.filter(([topic]) => topicSummary(filters, topic, resolvedRegionName) !== null).length
  const filterCountDescriptionId = appliedFilterCount > 0 ? 'complex-applied-filter-count' : undefined

  function recruitingSwitch(mobile: boolean) {
    return (
      <button
        key="recruiting"
        ref={mobile ? undefined : (node) => {
          if (node === null) delete triggerRefs.current.recruiting
          else triggerRefs.current.recruiting = node
        }}
        className={`${mobile ? styles.mobileTrigger : styles.trigger} ${styles.recruitingToggle}`}
        type="button"
        aria-label="모집중"
        role="switch"
        aria-checked={recruiting}
        tabIndex={mobile ? undefined : rovingTopic === 'recruiting' ? 0 : -1}
        onFocus={mobile ? undefined : () => setRovingTopic('recruiting')}
        onClick={() => {
          measurement.reason('toggle')
          setOpenTopic(null)
          setErrorMessage(null)
          const next = { ...filters }
          if (recruiting) delete next.applicationStatuses
          else next.applicationStatuses = RECRUITING_APPLICATION_STATUSES
          measurement.apply(next, 'immediate', { topic: 'applicationStatus', layout: mobile ? 'mobile' : 'desktop', method: 'choice' })
          onApply(next)
        }}
      >
        <span>모집중</span>
      </button>
    )
  }

  return (
    <section ref={rootRef} className={styles.root}>
      {appliedFilterCount > 0 && (
        <span id={filterCountDescriptionId} className={styles.visuallyHidden}>
          적용 중인 필터 {appliedFilterCount}개
        </span>
      )}
      <div className={styles.desktopFilters}>
        <div
          className={styles.toolbar}
          role="toolbar"
          aria-label="단지 검색 필터"
          onKeyDown={moveToolbarFocus}
        >
          <div className={styles.scrollArea}>
          <div className={styles.scroller}>
            <div className={styles.primaryFilters}>
              {DESKTOP_PRIMARY_TOPICS.map(([topic, label]) => {
                if (topic === 'recruiting') return null
                const expanded = topic === openTopic
                const summary = topic === 'all' ? null : topicSummary(
                  filters,
                  topic,
                  resolvedRegionName,
                )
                const summaryId = `complex-${topic}-filter-summary`
                return (
                  <Fragment key={topic}>
                    <button
                      ref={(node) => {
                        if (node === null) {
                          delete triggerRefs.current[topic]
                        } else {
                          triggerRefs.current[topic] = node
                        }
                      }}
                      className={styles.trigger}
                      data-topic={topic}
                      type="button"
                      title={summary ?? label}
                      tabIndex={rovingTopic === topic ? 0 : -1}
                      aria-controls={`complex-${topic}-filter-popover`}
                      aria-describedby={
                        topic === 'all' ? filterCountDescriptionId : summary === null ? undefined : summaryId
                      }
                      aria-expanded={expanded}
                      aria-label={`${label} 필터 ${expanded ? '닫기' : '열기'}`}
                      data-active={topic === 'all' ? appliedFilterCount > 0 : summary !== null}
                      onFocus={() => setRovingTopic(topic)}
                      onClick={() => {
                        measurement.reason('toggle')
                        setErrorMessage(null)
                        setDesktopInitialFilters(latestAppliedFilters())
                        if (topic === 'all') {
                          setDesktopFormRevision((current) => current + 1)
                        }
                        setOpenTopic(
                          (current) => current === topic ? null : topic,
                        )
                      }}
                    >
                      {topic === 'all' && <AllFiltersIcon />}
                      <span className={styles.triggerText} aria-hidden="true">
                        {summary ?? label}
                      </span>
                      {topic === 'all' && appliedFilterCount > 0 && (
                        <span className={styles.filterCount} aria-hidden="true">{appliedFilterCount}</span>
                      )}
                      <span
                        className={`${styles.chevron}${
                          expanded ? ` ${styles.chevronExpanded}` : ''
                        }`}
                        aria-hidden="true"
                      />
                    </button>
                    {summary !== null && (
                      <span className={styles.visuallyHidden} id={summaryId}>
                        적용됨: {summary}
                      </span>
                    )}
                  </Fragment>
                )
              })}
            </div>
          </div>
          </div>
          <div className={styles.recruitingRow}>{recruitingSwitch(false)}</div>
        </div>

        {openTopic !== null && openLabel !== null && headingId !== undefined && (
          <section
            className={styles.popover}
            id={`complex-${openTopic}-filter-popover`}
            aria-labelledby={headingId}
            data-topic={openTopic}
            style={{
              '--popover-anchor-x': `${popoverPlacement.anchorX}px`,
              '--popover-left': `${popoverPlacement.left}px`,
              '--popover-top': `${popoverPlacement.top}px`,
              '--popover-width': `${popoverPlacement.width}px`,
            } as CSSProperties}
          >
            <form
              key={`${openTopic}-${desktopFormRevision}`}
              ref={desktopFormRef}
              className={styles.form}
              onSubmit={(event) => event.preventDefault()}
              onChange={changeFilter}
            >
              <header className={styles.popoverHeader}>
                <IconButton
                  ref={desktopResetRef}
                  className={styles.reset}
                  type="button"
                  label={`${openLabel} 필터 초기화`}
                  onClick={resetDesktopFilters}
                >
                  <ResetFiltersIcon />
                </IconButton>
                <h2 className={styles.popoverHeading} id={headingId}>
                  {openLabel} 필터
                </h2>
                <IconButton
                  className={styles.close}
                  type="button"
                  label={`${openLabel} 필터 패널 닫기`}
                  onClick={() => {
                    measurement.reason('close_button')
                    setOpenTopic(null)
                    setErrorMessage(null)
                    triggerRefs.current[openTopic]?.focus()
                  }}
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true" focusable="false">
                    <path d="m5 5 14 14M19 5 5 19" />
                  </svg>
                </IconButton>
              </header>
              <div className={styles.fields}>
                {openTopic === 'all'
                  ? <AllFilterFields filters={desktopInitialFilters} regionRepository={regionRepository}
                    onRegionReset={resetRegionDescendants}
                    onRangeChange={(topic, values) => applyImmediateTopic(desktopFormRef.current, topic, values)} />
                  : <ComplexFilterFields filters={desktopInitialFilters} regionRepository={regionRepository}
                    topic={openTopic} onRangeChange={applyQuickFilter} onRegionReset={resetRegionDescendants} />}
              </div>
              {errorMessage !== null && (
                <p className={styles.error} role="alert">{errorMessage}</p>
              )}
            </form>
          </section>
        )}
      </div>

      <div
        className={styles.mobileToolbar}
        role="toolbar"
        aria-label="모바일 단지 검색 필터"
      >
        <div className={styles.mobileScroller}>
        {MOBILE_PRIMARY_TOPICS.map(([topic, label]) => {
          if (topic === 'recruiting') return null
          const summary = topic === 'all' ? null : topicSummary(filters, topic, resolvedRegionName)
          return (
            <button
              key={topic}
              className={styles.mobileTrigger}
              data-topic={topic}
              type="button"
              title={summary ?? label}
              aria-controls="mobile-complex-filter-sheet"
              aria-expanded={mobileSheetOpen && mobileInitialTopic === topic}
              aria-label={`모바일 ${label} 필터 열기`}
              aria-describedby={topic === 'all' ? filterCountDescriptionId : undefined}
              data-active={topic === 'all' ? appliedFilterCount > 0 : summary !== null}
              onClick={(event) => openMobileSheet(topic, event.currentTarget)}
            >
              {topic === 'all' && <AllFiltersIcon />}
              <span>{summary ?? label}</span>
              {topic === 'all' && appliedFilterCount > 0 && (
                <span className={styles.filterCount} aria-hidden="true">{appliedFilterCount}</span>
              )}
            </button>
          )
        })}
        </div>
        <div className={styles.recruitingRow}>{recruitingSwitch(true)}</div>
      </div>

      {mobileSheetOpen && createPortal(
        <div
          className={styles.mobileBackdrop}
          onPointerDown={(event) => {
            if (event.target === event.currentTarget) {
              closeMobileSheet('outside')
            }
          }}
        >
          <section
            ref={mobileSheetRef}
            className={styles.mobileSheet}
            id="mobile-complex-filter-sheet"
            role="dialog"
            aria-modal="true"
            aria-labelledby="mobile-complex-filter-heading"
          >
            <form
              key={`mobile-${mobileFormRevision}-${searchFiltersSignature(mobileDraftFilters)}`}
              ref={mobileFormRef}
              className={styles.mobileForm}
              aria-label="단지 필터 조건"
              onSubmit={event => event.preventDefault()}
              onChange={changeFilter}
            >
              <header className={styles.mobileSheetHeader}>
                <IconButton size="lg"
                  ref={mobileResetRef}
                  className={styles.mobileReset}
                  type="button"
                  label={`${desktopTopicLabel(mobileInitialTopic)} 필터 초기화`}
                  onClick={resetMobileSheet}
                >
                  <ResetFiltersIcon />
                </IconButton>
                <h2 id="mobile-complex-filter-heading">{desktopTopicLabel(mobileInitialTopic)} 필터</h2>
                <IconButton size="lg"
                  ref={mobileCloseRef}
                  className={styles.mobileClose}
                  type="button"
                  label="단지 필터 닫기"
                  onClick={() => closeMobileSheet()}
                >
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true" focusable="false">
                    <path d="m5 5 14 14M19 5 5 19" />
                  </svg>
                </IconButton>
              </header>

              <div
                ref={mobileSheetBodyRef}
                className={styles.mobileSheetBody}
              >
                {(mobileInitialTopic === 'all'
                  ? ALL_FILTER_TOPICS
                  : MOBILE_SHEET_TOPICS.filter(([topic]) => topic === mobileInitialTopic)).map(([topic, label]) => (
                  <section
                    key={topic}
                    className={styles.mobileTopic}
                    data-mobile-topic={topic}
                  >
                    {(topic === 'region' || topic === 'price') && (
                      <h3>{label}</h3>
                    )}
                    <ComplexFilterFields
                      filters={mobileDraftFilters}
                      regionRepository={regionRepository}
                      topic={topic}
                      onRegionReset={resetRegionDescendants}
                      onRangeChange={values => applyImmediateTopic(mobileFormRef.current, topic, values)}
                    />
                  </section>
                ))}
                {errorMessage !== null && (
                  <p className={styles.mobileError} role="alert">
                    {errorMessage}
                  </p>
                )}
              </div>

            </form>
          </section>
        </div>,
        document.body,
      )}
    </section>
  )
}

function ResetFiltersIcon() {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" aria-hidden="true" focusable="false">
      <path d="M19.5 10a8 8 0 1 0-.4 6M20 4v6h-6" />
    </svg>
  )
}

function AllFiltersIcon() {
  return (
    <svg className={styles.detailIcon} viewBox="0 0 24 24" fill="none" aria-hidden="true">
      <path d="M3 7h4m4 0h10M3 17h10m4 0h4" />
      <circle cx="9" cy="7" r="2" />
      <circle cx="15" cy="17" r="2" />
    </svg>
  )
}

function focusableElements(container: HTMLElement) {
  return [...container.querySelectorAll<HTMLElement>(
    'button:not([disabled]), select:not([disabled]), input:not([type="hidden"]):not([disabled]), [tabindex]:not([tabindex="-1"])',
  )].filter((element) => !element.hasAttribute('hidden'))
}

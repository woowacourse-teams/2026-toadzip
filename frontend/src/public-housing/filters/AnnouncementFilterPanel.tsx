import { useMobileViewport } from '../../design-system/useMobileViewport'
import { useFilterMeasurement } from './useFilterMeasurement'
import { Button } from '../../design-system/components/Button'
import { IconButton } from '../../design-system/components/IconButton'
import { Icon } from '../../design-system/components/Icon'
import { type FormEvent, type ReactNode, useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { leaveAsPanel } from '../../design-system/exitMotion'
import { useBackToClose } from '../../design-system/useBackToClose'
import {
  type PublicHousingRegionRepository,
  publicHousingRegionRepository,
} from '../../housing/publicHousingRegionRepository.ts'
import type { AnnouncementSearchFilters } from '../../housing/publicHousingRepository.ts'
import {
  RENTAL_TYPE_OPTIONS, ANNOUNCEMENT_STATUS_OPTIONS, AGENCY_OPTIONS, RECRUITMENT_TYPE_OPTIONS,
} from '../../housing/searchFilterOptions.ts'
import { RegionFilterFields } from './RegionFilterFields.tsx'
import { RentalTypeGuide } from './RentalTypeGuide.tsx'
import { announcementFiltersFromForm } from './searchFilterForm.ts'
import { searchFiltersSignature } from './searchFilterLocation.ts'
import styles from './AnnouncementFilterPanel.module.css'

interface AnnouncementFilterPanelProps {
  readonly filters: AnnouncementSearchFilters
  readonly onApply: (filters: AnnouncementSearchFilters) => void
  readonly regionRepository?: PublicHousingRegionRepository
  /** 필터 버튼 왼쪽에 놓는 목록 탭 */
  readonly tabs?: ReactNode
  /** 지금 조건에 맞는 공고 수. 아직 모르면 null */
  readonly resultCount?: number | null
  /** 지금 목록에 보이는 공고를 고른 조건. 새 목록을 기다리는 동안은 filters와 다르다. */
  readonly shownFiltersKey?: string
}

export function AnnouncementFilterPanel({
  filters,
  onApply,
  regionRepository = publicHousingRegionRepository,
  tabs,
  resultCount = null,
  shownFiltersKey,
}: AnnouncementFilterPanelProps) {
  const mobile = useMobileViewport()
  const [open, setOpen] = useState(false)
  const [formFilters, setFormFilters] = useState(filters)
  const [formRevision, setFormRevision] = useState(0)
  const pendingSignaturesRef = useRef<string[]>([])
  const rootRef = useRef<HTMLElement>(null)
  const measurement = useFilterMeasurement('announcement', open ? 'all' : null, mobile ? 'mobile' : 'desktop', rootRef, filters)
  const formRef = useRef<HTMLFormElement>(null)
  const attachForm = useCallback((form: HTMLFormElement) => {
    formRef.current = form
    const leave = leaveAsPanel(form)
    return () => {
      formRef.current = null
      leave?.()
    }
  }, [])
  const toggleRef = useRef<HTMLButtonElement>(null)
  const closeRef = useRef<HTMLButtonElement>(null)
  const restoreFocusRef = useRef(false)
  const [appliedKey, setAppliedKey] = useState<string | null>(null)
  const panelId = 'announcement-search-filter-panel'
  const summaryId = `${panelId}-summary`
  const appliedCount = appliedFilterCount(filters)
  const filtersKey = searchFiltersSignature(filters)
  const formKey = `${formRevision}:${searchFiltersSignature(formFilters)}`
  const previousFiltersKeyRef = useRef(filtersKey)

  useEffect(() => {
    if (previousFiltersKeyRef.current === filtersKey) return
    previousFiltersKeyRef.current = filtersKey
    const appliedIndex = pendingSignaturesRef.current.indexOf(filtersKey)
    if (appliedIndex >= 0) {
      pendingSignaturesRef.current.splice(0, appliedIndex + 1)
      return
    }
    pendingSignaturesRef.current = []
    setFormFilters(filters)
    // History can return to the initial defaults while the live inputs have changed.
    setFormRevision((revision) => revision + 1)
  }, [filters, filtersKey])

  useEffect(() => {
    if (open) {
      closeRef.current?.focus()
    } else if (restoreFocusRef.current) {
      toggleRef.current?.focus()
      restoreFocusRef.current = false
    }
  }, [open, formKey])

  function close(reason: 'apply' | 'close_button' | 'escape' | 'toggle' = 'close_button') {
    measurement.reason(reason)
    restoreFocusRef.current = true
    setAppliedKey(null)
    setOpen(false)
  }

  useBackToClose(open, () => close('escape'))

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (mobile) return
    const data = new FormData(event.currentTarget)
    const nextFilters = withListState(announcementFiltersFromForm(data))
    measurement.apply(nextFilters, 'submit')
    onApply(nextFilters)
    setAppliedKey(searchFiltersSignature(nextFilters))
  }

  // 바로 닫으면 거르기 전 목록이 먼저 비친다. 목록이 고른 조건으로 바뀔 때 함께 닫는다.
  useLayoutEffect(() => {
    if (appliedKey !== null && (shownFiltersKey === undefined || shownFiltersKey === appliedKey)) close('apply')
  })

  function changeFilter(event: FormEvent<HTMLFormElement>) {
    const target = event.target
    if (!(target instanceof HTMLInputElement || target instanceof HTMLSelectElement)) return
    const data = new FormData(event.currentTarget)
    // Descendant region controls reset after this bubbling change handler.
    if (target.name === 'provinceCode') data.set('districtCode', '')
    if (target.name === 'provinceCode' || target.name === 'districtCode') data.set('neighborhoodCode', '')
    const next = withListState(announcementFiltersFromForm(data))
    const nextSignature = searchFiltersSignature(next)
    if (nextSignature === (pendingSignaturesRef.current.at(-1) ?? filtersKey)) return
    pendingSignaturesRef.current.push(nextSignature)
    measurement.apply(next, 'immediate')
    onApply(next)
  }

  function reset() {
    const next = withListState({})
    measurement.reset('all', 'applied')
    measurement.apply(next, 'reset')
    pendingSignaturesRef.current.push(searchFiltersSignature(next))
    formRef.current?.reset()
    setFormFilters(next)
    closeRef.current?.focus()
    onApply(next)
  }

  // 필터를 바꿔도 목록의 정렬과 보고 있는 탭은 그대로 둔다.
  function withListState(next: AnnouncementSearchFilters): AnnouncementSearchFilters {
    return {
      ...next,
      ...(filters.sort ? { sort: filters.sort } : {}),
      ...(filters.closed ? { closed: true } : {}),
    }
  }

  return (
    <section ref={rootRef} className={styles.panel} aria-label="공고 검색 필터">
      <div className={styles.toolbar} role="group" aria-label="공고 목록 도구">
        {tabs}
          <button
            ref={toggleRef}
            className={styles.toggle}
            type="button"
            aria-label={`공고 필터 ${open ? '접기' : '열기'}`}
            aria-controls={panelId}
            aria-describedby={summaryId}
            aria-expanded={open}
            onClick={() => {
              if (open) close('toggle')
              else {
                setFormFilters(filters)
                setOpen(true)
              }
            }}
          >
            <Icon name="tune" size={18} />
            <span>필터{appliedCount > 0 && <b aria-hidden="true"> {appliedCount}</b>}</span>
            <span id={summaryId} className={styles.visuallyHidden}>
              {appliedCount > 0 ? `${appliedCount}개 적용` : '조건 선택'}
            </span>
          </button>
      </div>

      {open && (
        <form
          ref={attachForm}
          key={formKey}
          id={panelId}
          className={styles.form}
          onSubmit={submit}
          onChange={mobile ? changeFilter : undefined}
          onKeyDown={(event) => {
            if (event.key === 'Escape') {
              event.preventDefault()
              close('escape')
            }
          }}
        >
          <div className={styles.header}>
            <h2>공고 필터</h2>
            <IconButton ref={closeRef} type="button" label="공고 필터 닫기" onClick={() => close()}>
              <Icon name="close" />
            </IconButton>
          </div>
          <div className={styles.fields}>
            <div className={styles.grid}>
              <RegionFilterFields
                includeSubdistricts
                initialRegionCode={formFilters.regionCode ?? ''}
                messageId="announcement-region-district-load-error"
                loadingMessage="시·군·구 목록을 불러오는 중이에요."
                styles={{
                  regionFields: styles.regionFields,
                  field: styles.field,
                  regionError: styles.regionError,
                }}
                repository={regionRepository}
              />
              <FilterCheckboxGroup
                label="임대유형"
                name="rentalTypes"
                defaultValues={formFilters.rentalTypes}
                options={RENTAL_TYPE_OPTIONS}
                footer={<RentalTypeGuide />}
              />
              {!filters.closed && <FilterCheckboxGroup
                label="모집상태"
                name="applicationStatuses"
                defaultValues={formFilters.applicationStatuses}
                options={ANNOUNCEMENT_STATUS_OPTIONS}
              />}
              <FilterCheckboxGroup
                label="공급기관"
                name="agencyCodes"
                defaultValues={formFilters.agencyCodes}
                options={AGENCY_OPTIONS}
              />
              <FilterCheckboxGroup
                label="모집유형"
                name="recruitmentTypes"
                defaultValues={formFilters.recruitmentTypes}
                options={RECRUITMENT_TYPE_OPTIONS}
              />
            </div>
          </div>

          <div className={styles.actions}>
            <Button variant="secondary" size="lg" onClick={reset}>초기화</Button>
            {mobile
              ? <Button className={styles.apply} size="lg" onClick={() => close()}>
                  {resultCount === null ? '공고 보기' : `공고 ${resultCount.toLocaleString('ko-KR')}건 보기`}
                </Button>
              : <Button className={styles.apply} size="lg" type="submit">공고 보기</Button>}
          </div>
        </form>
      )}
    </section>
  )
}

function FilterCheckboxGroup({
  defaultValues = [],
  label,
  name,
  options,
  footer,
}: {
  readonly footer?: ReactNode
  readonly defaultValues?: readonly string[]
  readonly label: string
  readonly name: string
  readonly options: readonly (readonly [string, string])[]
}) {
  const selected = new Set(defaultValues)
  return (
    <fieldset className={styles.choiceGroup}>
      <legend>{label}</legend>
      <div className={styles.choiceOptions}>
        {options.map(([value, optionLabel]) => (
          <label key={value} className={styles.choice}>
            <input
              type="checkbox"
              name={name}
              value={value}
              defaultChecked={selected.has(value)}
            />
            <span>{optionLabel}</span>
          </label>
        ))}
      </div>
      {footer}
    </fieldset>
  )
}

function appliedFilterCount(filters: AnnouncementSearchFilters) {
  return [
    filters.regionCode,
    filters.rentalTypes?.length,
    !filters.closed && filters.applicationStatuses?.length,
    filters.agencyCodes?.length,
    filters.recruitmentTypes?.length,
  ].filter(Boolean).length
}

import { type CSSProperties, type InputHTMLAttributes, type PointerEvent, useEffect, useRef, useState } from 'react'
import { selectedPresets, togglePresetRange } from './presetSelection'
import styles from './DualRangeFilter.module.css'

const RANGE_TOUCH_TARGET_SIZE = 44

export interface DualRangeFilterPreset {
  readonly label: string
  readonly minimum: number | null
  readonly maximum: number | null
}

export interface DualRangeFilterProps {
  readonly legend: string
  readonly minimumName: string
  readonly maximumName: string
  readonly minimum: number
  readonly maximum: number
  readonly step: number
  readonly majorStep: number
  readonly initialMinimum: number | null
  readonly initialMaximum: number | null
  readonly formatValue: (value: number) => string
  readonly formatTick: (value: number) => string
  readonly presets: readonly DualRangeFilterPreset[]
  readonly preserveInitialValuesUntilChange?: boolean
  readonly onChange?: (minimum: number | null, maximum: number | null) => void
}

export function DualRangeFilter({
  legend,
  minimumName,
  maximumName,
  minimum,
  maximum,
  step,
  majorStep,
  initialMinimum,
  initialMaximum,
  formatValue,
  formatTick,
  presets,
  preserveInitialValuesUntilChange = false,
  onChange,
}: DualRangeFilterProps) {
  validateDomain(minimum, maximum, step, majorStep)
  const fieldsetRef = useRef<HTMLFieldSetElement>(null)
  const minimumInputRef = useRef<HTMLInputElement>(null)
  const maximumInputRef = useRef<HTMLInputElement>(null)
  const dragRef = useRef<{
    pointerId: number
    startX: number
    trackWidth: number
    minimum: number
    maximum: number
    handle: 'minimum' | 'maximum' | null
  } | null>(null)
  const analyticsInteractingRef = useRef(false)
  const analyticsChangedRef = useRef(false)
  function emitRangeChange(method: 'slider' | 'preset', presetId?: string) {
    fieldsetRef.current?.dispatchEvent(new CustomEvent('toadzip:filter-range-changed', { bubbles: true, detail: { field: minimumName, method, presetId } }))
  }
  function finishAnalyticsInteraction() {
    analyticsInteractingRef.current = false
    if (analyticsChangedRef.current) emitRangeChange('slider')
    analyticsChangedRef.current = false
  }
  function sliderChanged() {
    if (analyticsInteractingRef.current) analyticsChangedRef.current = true
    else emitRangeChange('slider')
  }
  const interactingRef = useRef(false)
  const pendingRangeRef = useRef<readonly [number | null, number | null] | null>(null)
  const [normalizedInitialMinimum, normalizedInitialMaximum] = normalizeRange(
    initialMinimum,
    initialMaximum,
    minimum,
    maximum,
    step,
  )
  const [selectedMinimum, setSelectedMinimum] = useState(
    normalizedInitialMinimum,
  )
  const [selectedMaximum, setSelectedMaximum] = useState(
    normalizedInitialMaximum,
  )
  const [minimumChanged, setMinimumChanged] = useState(false)
  const [maximumChanged, setMaximumChanged] = useState(false)
  const rangeText = selectedMinimum === minimum
    ? selectedMaximum === maximum
      ? '전체'
      : `${formatValue(selectedMaximum)} 이하`
    : selectedMaximum === maximum
      ? `${formatValue(selectedMinimum)} 이상`
      : `${formatValue(selectedMinimum)}~${formatValue(selectedMaximum)}`
  const startPercentage = rangePercentage(selectedMinimum, minimum, maximum)
  const endPercentage = rangePercentage(selectedMaximum, minimum, maximum)
  const rangeStyle = {
    '--range-start': `${startPercentage}%`,
    '--range-end': `${endPercentage}%`,
    '--minimum-input-compensation': `${roundToDecimalPlaces(
      RANGE_TOUCH_TARGET_SIZE * (1 - endPercentage / 100),
      10,
    )}px`,
    '--maximum-input-compensation': `${roundToDecimalPlaces(
      RANGE_TOUCH_TARGET_SIZE * (startPercentage / 100),
      10,
    )}px`,
  } as CSSProperties
  const presetRanges = presets.map((preset) => normalizeRange(preset.minimum, preset.maximum, minimum, maximum, step))
  const selections = selectedPresets(presetRanges, [selectedMinimum, selectedMaximum], [minimum, maximum])
  const majorTicks = createMajorTicks(minimum, maximum, majorStep)

  useEffect(() => {
    const form = fieldsetRef.current?.form
    if (form === null || form === undefined) {
      return
    }
    const reset = () => {
      setSelectedMinimum(normalizedInitialMinimum)
      setSelectedMaximum(normalizedInitialMaximum)
      setMinimumChanged(false)
      setMaximumChanged(false)
    }
    form.addEventListener('reset', reset)
    return () => form.removeEventListener('reset', reset)
  }, [normalizedInitialMaximum, normalizedInitialMinimum])

  function changeRange(nextMinimum: number, nextMaximum: number, changeMinimum: boolean, changeMaximum: boolean) {
    const minimumWasChanged = minimumChanged || changeMinimum
    const maximumWasChanged = maximumChanged || changeMaximum
    setSelectedMinimum(nextMinimum)
    setSelectedMaximum(nextMaximum)
    setMinimumChanged(minimumWasChanged)
    setMaximumChanged(maximumWasChanged)
    const submittedMinimum = preservedSubmissionValue(
      initialMinimum, nextMinimum, minimum, maximum, minimum,
      preserveInitialValuesUntilChange, minimumWasChanged, maximumWasChanged,
      initialMinimum === null || initialMinimum <= nextMaximum,
    )
    const submittedMaximum = preservedSubmissionValue(
      initialMaximum, nextMaximum, minimum, maximum, maximum,
      preserveInitialValuesUntilChange, maximumWasChanged, minimumWasChanged,
      initialMaximum === null || nextMinimum <= initialMaximum,
    )
    const values = [
      submittedMinimum === '' ? null : submittedMinimum,
      submittedMaximum === '' ? null : submittedMaximum,
    ] as const
    if (interactingRef.current) {
      pendingRangeRef.current = values
    } else {
      onChange?.(...values)
    }
  }

  function finishInteraction() {
    interactingRef.current = false
    const pending = pendingRangeRef.current
    pendingRangeRef.current = null
    if (pending !== null) onChange?.(...pending)
  }

  function movePointer(event: PointerEvent<HTMLDivElement>) {
    const drag = dragRef.current
    if (drag === null || event.pointerId !== drag.pointerId) return
    const delta = event.clientX - drag.startX
    // 겹친 터치 영역에서는 실제 값이 바뀌는 드래그 방향으로 손잡이를 고른다.
    if (drag.handle === null && delta === 0) return
    const handle = drag.handle ?? (delta < 0 ? 'minimum' : 'maximum')
    const nextValue = normalizeValue(
      (handle === 'minimum' ? drag.minimum : drag.maximum)
        + delta / drag.trackWidth * (maximum - minimum),
      minimum, maximum, step,
    )
    const nextMinimum = handle === 'minimum' ? Math.min(nextValue, drag.maximum) : drag.minimum
    const nextMaximum = handle === 'maximum' ? Math.max(nextValue, drag.minimum) : drag.maximum
    if (nextMinimum === selectedMinimum && nextMaximum === selectedMaximum) return
    if (drag.handle === null) {
      drag.handle = handle
      const inputRef = handle === 'minimum' ? minimumInputRef : maximumInputRef
      inputRef.current?.focus()
      interactingRef.current = true
      analyticsInteractingRef.current = true
    }
    changeRange(nextMinimum, nextMaximum, handle === 'minimum', handle === 'maximum')
    sliderChanged()
  }

  function startPointer(event: PointerEvent<HTMLDivElement>) {
    if (event.button !== 0 || dragRef.current !== null) return
    const rect = event.currentTarget.getBoundingClientRect()
    const trackWidth = rect.width - RANGE_TOUCH_TARGET_SIZE
    if (trackWidth <= 0) return
    event.preventDefault()
    const start = rect.left + RANGE_TOUCH_TARGET_SIZE / 2
    const minimumX = start + startPercentage / 100 * trackWidth
    const maximumX = start + endPercentage / 100 * trackWidth
    const minimumDistance = Math.abs(event.clientX - minimumX)
    const maximumDistance = Math.abs(event.clientX - maximumX)
    const overlaps = Math.max(minimumDistance, maximumDistance) <= RANGE_TOUCH_TARGET_SIZE / 2
    const handle = overlaps ? null : minimumDistance < maximumDistance ? 'minimum' : 'maximum'
    if (handle !== null) {
      const inputRef = handle === 'minimum' ? minimumInputRef : maximumInputRef
      inputRef.current?.focus()
    }
    interactingRef.current = true
    analyticsInteractingRef.current = true
    dragRef.current = {
      pointerId: event.pointerId,
      startX: event.clientX,
      trackWidth,
      minimum: selectedMinimum,
      maximum: selectedMaximum,
      handle,
    }
    event.currentTarget.setPointerCapture?.(event.pointerId)
    // 손잡이 밖의 트랙을 누르면 가까운 손잡이를 그 위치로 옮긴다.
    if (Math.min(minimumDistance, maximumDistance) > RANGE_TOUCH_TARGET_SIZE / 2) {
      dragRef.current.startX = handle === 'minimum' ? minimumX : maximumX
      movePointer(event)
    }
  }

  function finishPointer(event: PointerEvent<HTMLDivElement>) {
    if (dragRef.current === null || event.pointerId !== dragRef.current.pointerId) return
    dragRef.current = null
    finishAnalyticsInteraction()
    finishInteraction()
  }

  const interactionEvents: InputHTMLAttributes<HTMLInputElement> = onChange ? {
    onPointerDown: (event) => {
      interactingRef.current = true
      event.currentTarget.setPointerCapture?.(event.pointerId)
    },
    onPointerUp: finishInteraction,
    onPointerCancel: finishInteraction,
    onLostPointerCapture: finishInteraction,
    onBlur: finishInteraction,
    onKeyDown: (event) => {
      if (['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Home', 'End', 'PageUp', 'PageDown'].includes(event.key)) {
        interactingRef.current = true
      }
    },
    onKeyUp: finishInteraction,
  } : {}

  return (
    <fieldset ref={fieldsetRef} className={styles.filter} style={rangeStyle}
      onPointerDownCapture={(event) => { if (event.target instanceof HTMLInputElement && event.target.type === 'range') analyticsInteractingRef.current = true }}
      onPointerUpCapture={finishAnalyticsInteraction} onPointerCancelCapture={finishAnalyticsInteraction}
      onLostPointerCaptureCapture={finishAnalyticsInteraction} onBlurCapture={finishAnalyticsInteraction}
      onKeyDownCapture={(event) => { if (event.target instanceof HTMLInputElement && event.target.type === 'range' && ['ArrowLeft', 'ArrowRight', 'ArrowUp', 'ArrowDown', 'Home', 'End', 'PageUp', 'PageDown'].includes(event.key)) analyticsInteractingRef.current = true }}
      onKeyUpCapture={finishAnalyticsInteraction}>
      <legend className={styles.legend}>{legend}</legend>
      <div className={styles.header}>
        <span className={styles.label} aria-hidden="true">
          {legend}
        </span>
        <output
          className={styles.output}
          role="status"
          aria-atomic="true"
          aria-label={`${legend} 선택 범위`}
        >
          {rangeText}
        </output>
      </div>

      {presets.length > 0 && (
        <div
          className={styles.presets}
          role="group"
          aria-label={`${legend} 빠른 선택`}
        >
          {presets.map((preset, index) => {
            const selected = selections[index]

            return (
              <button
                key={preset.label}
                className={styles.preset}
                type="button"
                aria-pressed={selected}
                onClick={() => {
                  if (!selected) emitRangeChange('preset', `preset_${index + 1}`)
                  const [nextMinimum, nextMaximum] = togglePresetRange(presetRanges, selections, index) ?? [minimum, maximum]
                  changeRange(nextMinimum, nextMaximum, true, true)
                }}
              >
                {preset.label}
              </button>
            )
          })}
        </div>
      )}

      <div className={styles.slider}
        onPointerDown={startPointer} onPointerMove={movePointer}
        onPointerUp={finishPointer} onPointerCancel={finishPointer}
        onLostPointerCapture={finishPointer}>
        <div className={styles.track} aria-hidden="true">
          <span className={styles.selectedTrack} />
        </div>
        <input
          {...interactionEvents}
          ref={minimumInputRef}
          className={`${styles.rangeInput} ${styles.minimumInput}`}
          type="range"
          aria-label={`${legend} 최솟값`}
          aria-valuetext={formatValue(selectedMinimum)}
          aria-valuemin={minimum}
          aria-valuemax={selectedMaximum}
          min={minimum}
          max={selectedMaximum}
          step={step}
          value={selectedMinimum}
          onChange={(event) => {
            const nextValue = normalizeValue(
              Number(event.currentTarget.value),
              minimum,
              maximum,
              step,
            )
            if (nextValue !== selectedMinimum) sliderChanged()
            changeRange(Math.min(nextValue, selectedMaximum), selectedMaximum, true, false)
          }}
        />
        <input
          {...interactionEvents}
          ref={maximumInputRef}
          className={`${styles.rangeInput} ${styles.maximumInput}`}
          type="range"
          aria-label={`${legend} 최댓값`}
          aria-valuetext={formatValue(selectedMaximum)}
          aria-valuemin={selectedMinimum}
          aria-valuemax={maximum}
          min={selectedMinimum}
          max={maximum}
          step={step}
          value={selectedMaximum}
          onChange={(event) => {
            const nextValue = normalizeValue(
              Number(event.currentTarget.value),
              minimum,
              maximum,
              step,
            )
            if (nextValue !== selectedMaximum) sliderChanged()
            changeRange(selectedMinimum, Math.max(nextValue, selectedMinimum), false, true)
          }}
        />
      </div>

      <ol className={styles.ticks} aria-label={`${legend} 주요 눈금`}>
        {majorTicks.map((tick) => (
          <li
            key={tick}
            className={styles.tick}
            style={{ left: `${rangePercentage(tick, minimum, maximum)}%` }}
          >
            {formatTick(tick)}
          </li>
        ))}
      </ol>

      <input
        type="hidden"
        name={minimumName}
        value={preservedSubmissionValue(
          initialMinimum,
          selectedMinimum,
          minimum,
          maximum,
          minimum,
          preserveInitialValuesUntilChange,
          minimumChanged,
          maximumChanged,
          initialMinimum === null || initialMinimum <= selectedMaximum,
        )}
      />
      <input
        type="hidden"
        name={maximumName}
        value={preservedSubmissionValue(
          initialMaximum,
          selectedMaximum,
          minimum,
          maximum,
          maximum,
          preserveInitialValuesUntilChange,
          maximumChanged,
          minimumChanged,
          initialMaximum === null || selectedMinimum <= initialMaximum,
        )}
      />
    </fieldset>
  )
}

function preservedSubmissionValue(
  initialValue: number | null,
  selectedValue: number,
  minimum: number,
  maximum: number,
  domainBoundary: number,
  preserveInitialValuesUntilChange: boolean,
  changed: boolean,
  oppositeChanged: boolean,
  compatibleWithOppositeValue: boolean,
) {
  if (
    preserveInitialValuesUntilChange
    && !changed
    && (
      !oppositeChanged
      || isCompatibleInitialValue(
        initialValue,
        minimum,
        maximum,
        compatibleWithOppositeValue,
      )
    )
  ) {
    return initialValue ?? ''
  }
  return selectedValue === domainBoundary ? '' : selectedValue
}

function isCompatibleInitialValue(
  initialValue: number | null,
  minimum: number,
  maximum: number,
  compatibleWithOppositeValue: boolean,
) {
  return initialValue === null || (
    initialValue >= minimum
    && initialValue <= maximum
    && compatibleWithOppositeValue
  )
}

function createMajorTicks(minimum: number, maximum: number, majorStep: number) {
  if (!(majorStep > 0) || !(maximum > minimum)) {
    return [minimum, maximum].filter(
      (tick, index, ticks) => index === 0 || tick !== ticks[index - 1],
    )
  }
  const precision = decimalPlacesFor(minimum, maximum, majorStep)
  const count = Math.floor(
    roundToDecimalPlaces((maximum - minimum) / majorStep, 10),
  )
  const ticks = Array.from(
    { length: count + 1 },
    (_, index) => roundToDecimalPlaces(
      minimum + index * majorStep,
      precision,
    ),
  )
  if (ticks.at(-1) !== maximum) {
    ticks.push(maximum)
  }
  return ticks
}

function normalizeRange(
  selectedMinimum: number | null,
  selectedMaximum: number | null,
  minimum: number,
  maximum: number,
  step: number,
) {
  const normalizedMinimum = normalizeValue(
    selectedMinimum ?? minimum,
    minimum,
    maximum,
    step,
  )
  const normalizedMaximum = normalizeValue(
    selectedMaximum ?? maximum,
    minimum,
    maximum,
    step,
  )
  return [
    Math.min(normalizedMinimum, normalizedMaximum),
    Math.max(normalizedMinimum, normalizedMaximum),
  ] as const
}

function normalizeValue(
  value: number,
  minimum: number,
  maximum: number,
  step: number,
) {
  const clamped = Math.min(maximum, Math.max(minimum, value))
  if (clamped === minimum || clamped === maximum) {
    return clamped
  }
  const stepIndex = Math.round((clamped - minimum) / step)
  const snapped = minimum + stepIndex * step
  return Math.min(
    maximum,
    Math.max(
      minimum,
      roundToDecimalPlaces(
        snapped,
        decimalPlacesFor(minimum, maximum, step),
      ),
    ),
  )
}

function rangePercentage(value: number, minimum: number, maximum: number) {
  if (maximum === minimum) {
    return 0
  }
  return roundToDecimalPlaces(
    ((value - minimum) / (maximum - minimum)) * 100,
    10,
  )
}

function validateDomain(
  minimum: number,
  maximum: number,
  step: number,
  majorStep: number,
) {
  if (!Number.isFinite(minimum) || !Number.isFinite(maximum) || minimum >= maximum) {
    throw new Error('DualRangeFilter minimum과 maximum은 유효한 증가 구간이어야 합니다.')
  }
  if (!Number.isFinite(step) || step <= 0) {
    throw new Error('DualRangeFilter step은 0보다 큰 유한수여야 합니다.')
  }
  if (!isStepAligned(maximum, minimum, step)) {
    throw new Error('DualRangeFilter maximum은 minimum부터 step 단위에 맞아야 합니다.')
  }
  if (!Number.isFinite(majorStep) || majorStep <= 0) {
    throw new Error('DualRangeFilter majorStep은 0보다 큰 유한수여야 합니다.')
  }
}

function isStepAligned(value: number, minimum: number, step: number) {
  const steps = (value - minimum) / step
  const tolerance = Number.EPSILON * Math.max(1, Math.abs(steps)) * 8
  return Math.abs(steps - Math.round(steps)) <= tolerance
}

function decimalPlacesFor(...values: readonly number[]) {
  return Math.min(15, Math.max(...values.map(decimalPlaces)))
}

function decimalPlaces(value: number) {
  const [coefficient, exponentText] = Math.abs(value)
    .toString()
    .toLowerCase()
    .split('e')
  const fractionLength = coefficient.split('.')[1]?.length ?? 0
  const exponent = Number(exponentText ?? 0)
  return Math.max(0, fractionLength - exponent)
}

function roundToDecimalPlaces(value: number, places: number) {
  return Number(value.toFixed(places))
}

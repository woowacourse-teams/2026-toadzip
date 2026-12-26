import { captureProductEvent, createAnalyticsId } from '../../analytics/productAnalytics'
import type { MarkerHoverAttribution } from '../../analytics/markerHoverAnalytics'
import { isMobileViewport } from '../../design-system/useMobileViewport'
import { COMPLEX_MARKER_HEIGHT, createComplexMarkerButton, markerWidth, openMarkerCard, reservedMarkerWidth, showMarkerMembers, statusOrder } from './complexMarkerButton.ts'
import { bundleMarkers, bundleSplitZoom, isSpreadZoom, spreadBoxes, type MarkerBox } from './markerCrowding.ts'
import { offsetCameraTarget } from './mapCamera.ts'
import { renderedMarkerContentKey, renderedMarkerId, type RenderedMarker } from './markerData.ts'
import type {
  NaverMapAggregateMarker,
  NaverMapComplexMarker,
  NaverMapMarker,
} from './naverMapTypes.ts'

interface MarkerFocusTarget {
  readonly kind: RenderedMarker['kind']
  readonly id: string
}

interface MarkerSize {
  readonly width: number
  readonly height: number
}

export interface CreatedMarker {
  readonly button: HTMLButtonElement
  readonly dispose: () => void
  isInteracting: () => boolean
  /** 상자에 보이는 단지가 바뀐 뒤 펼친 카드와 강조를 맞춘다. */
  refreshPreview: () => void
  readonly overlay: naver.maps.Marker
  readonly rendered: RenderedMarker
  /** 지역 상자가 작은 상자로 바뀌었거나, 단지가 옆 상자에 묶여 숨은 중인지 */
  collapsed: boolean
  /** 이 상자가 보여 주는 단지. 둘 이상이면 묶음 상자이고, 비어 있으면 다른 상자에 묶였다. 지역 마커는 늘 비어 있다. */
  members: readonly NaverMapComplexMarker[]
  size: MarkerSize
  /** 보이는 크기가 바뀌면 지도 SDK에도 알린다. */
  readonly resize: (size: MarkerSize) => void
  presentation: MarkerPresentation | null
}

interface MarkerPresentation {
  readonly selected: boolean
  readonly highlighted: boolean
  readonly zIndex: number
}

export function updateAggregateMarkerAvailability(
  markers: readonly CreatedMarker[],
  disabled: boolean,
) {
  markers.forEach(({ button, rendered }) => {
    if (rendered.kind === 'aggregate') {
      button.disabled = disabled
    }
  })
}

interface CreateMarkerOptions {
  readonly interactionGroup?: MarkerInteractionGroup
  readonly hoverAttribution?: (complexId: string) => MarkerHoverAttribution | undefined
  readonly previewScopeId?: () => string
  readonly visibleCenterOffset?: () => { readonly x: number; readonly y: number } | undefined
  readonly enterDelay?: number
  readonly mapInstance: naver.maps.Map
  readonly maps: typeof naver.maps
  readonly marker: RenderedMarker
  readonly onAggregateMarkerSelect: (
    marker: NaverMapAggregateMarker,
  ) => void
  readonly onMarkerHighlight: ((complexId: string | null) => void) | undefined
  readonly onMarkerSelect: ((complexId: string, hover?: MarkerHoverAttribution) => void) | undefined
}

export function createMarker({
  interactionGroup,
  hoverAttribution,
  enterDelay,
  previewScopeId,
  visibleCenterOffset,
  mapInstance,
  maps,
  marker,
  onAggregateMarkerSelect,
  onMarkerHighlight,
  onMarkerSelect,
}: CreateMarkerOptions): CreatedMarker {
  const controller = new AbortController()
  const isAggregate = marker.kind === 'aggregate'
  const button = isAggregate
    ? aggregateMarkerButton(marker.marker)
    : createComplexMarkerButton(marker.marker)
  const size = isAggregate ? aggregateMarkerSize(marker.marker, false) : complexMarkerSize([marker.marker])
  const title = isAggregate
    ? aggregateMarkerTitle(marker.marker)
    : undefined
  bindMarkerActivation(button, (event) => {
    if (marker.kind === 'aggregate') {
      onAggregateMarkerSelect(marker.marker)
    } else if (created.members.length > 1) {
      zoomIntoBundle(maps, mapInstance, created.members, visibleCenterOffset?.())
    } else {
      const mouse = 'pointerType' in event ? event.pointerType === 'mouse' : event.detail > 0
      const hover = mouse ? hoverAttribution?.(marker.marker.id) : undefined
      if (hover) onMarkerSelect?.(marker.marker.id, hover)
      else onMarkerSelect?.(marker.marker.id)
    }
  }, controller.signal)
  const content = createMarkerContent(button, controller.signal, enterDelay)
  const icon = ({ width, height }: MarkerSize) => ({
    anchor: new maps.Point(width / 2, isAggregate ? height / 2 : height),
    content,
    size: new maps.Size(width, height),
  })
  const overlay = new maps.Marker({
    clickable: true,
    cursor: 'pointer',
    icon: icon(size),
    map: mapInstance,
    position: new maps.LatLng(marker.marker.latitude, marker.marker.longitude),
    title,
  })
  const created: CreatedMarker = {
    button,
    dispose: () => controller.abort(),
    isInteracting: () => false,
    refreshPreview: () => {},
    overlay,
    rendered: marker,
    collapsed: false,
    members: isAggregate ? [] : [marker.marker],
    size,
    resize: (nextSize) => {
      created.size = nextSize
      // SDK가 마커 내용을 다시 붙이면서 초점이 풀린다.
      const focused = document.activeElement === button
      overlay.setIcon(icon(nextSize))
      if (focused) button.focus({ preventScroll: true })
    },
    presentation: null,
  }
  if (marker.kind === 'complex') {
    const { isInteracting, refresh } = bindMarkerHighlight(button, () => created.members, (previewing) => {
      // 펼친 마커는 맨 위로 올리고, 접으면 겹침 순서에서 원래 자리로 돌려놓는다.
      overlay.setZIndex(previewing ? INTERACTING_Z_INDEX
        : created.presentation?.zIndex ?? COMPLEX_BAND * RANK_SPAN)
    }, (complexId) => onMarkerHighlight?.(complexId), controller.signal, previewScopeId, interactionGroup)
    created.isInteracting = isInteracting
    created.refreshPreview = refresh
  }
  return created
}

function complexMarkerSize(members: readonly NaverMapComplexMarker[]): MarkerSize {
  return { width: markerWidth(members), height: COMPLEX_MARKER_HEIGHT }
}

/** 묶음을 눌렀을 때 한 번에 갈라지는 배율까지 확대하고, 패널에 가리지 않는 자리 가운데로 옮긴다. */
function zoomIntoBundle(
  maps: typeof naver.maps, mapInstance: naver.maps.Map, members: readonly NaverMapComplexMarker[],
  screenOffset: { readonly x: number; readonly y: number } | undefined,
) {
  const middle = (values: readonly number[]) => (Math.min(...values) + Math.max(...values)) / 2
  const zoom = bundleSplitZoom(members, mapInstance.getZoom(), COMPLEX_BOX)
  const target = offsetCameraTarget(maps, mapInstance, {
    latitude: middle(members.map(({ latitude }) => latitude)),
    longitude: middle(members.map(({ longitude }) => longitude)),
    zoom,
    screenOffset,
  })
  const center = new maps.LatLng(target.latitude, target.longitude)
  if (prefersReducedMotion()) {
    mapInstance.setCenter(center)
    mapInstance.setZoom(zoom)
  } else {
    mapInstance.morph(center, zoom)
  }
}

function prefersReducedMotion() {
  return typeof window.matchMedia === 'function'
    && window.matchMedia('(prefers-reduced-motion: reduce)').matches
}

function createMarkerContent(
  button: HTMLButtonElement,
  signal: AbortSignal,
  enterDelay: number | undefined,
) {
  const content = document.createElement('div')
  const motion = document.createElement('div')
  content.className = 'housing-marker-content'
  motion.append(button)
  content.append(motion)
  if (enterDelay !== undefined && !prefersReducedMotion()) {
    motion.className = 'housing-marker-enter'
    motion.style.setProperty('--marker-enter-delay', `${enterDelay}ms`)
    const finishEntry = (event: Event) => {
      if (event.target !== motion) {
        return
      }
      motion.classList.remove('housing-marker-enter')
      motion.style.removeProperty('--marker-enter-delay')
      motion.removeEventListener('animationend', finishEntry)
      motion.removeEventListener('animationcancel', finishEntry)
    }
    motion.addEventListener('animationend', finishEntry, { signal })
    motion.addEventListener('animationcancel', finishEntry, { signal })
  }
  return content
}

const DRAG_CLICK_TOLERANCE_PX = 5
/** 접수중, 공고중, 금액을 아는 단지 순서로 상자 자리를 준다. */
const COMPLEX_BOX: MarkerBox<NaverMapComplexMarker> = {
  height: COMPLEX_MARKER_HEIGHT,
  width: reservedMarkerWidth,
  priority: (marker) => statusOrder(marker) === 2 && marker.deposit === null && marker.monthlyRent === null ? 3 : statusOrder(marker),
}
/** 지역 상자가 제자리에서 이보다 멀어지면 모두 작은 상자로 바꾼다(px) */
const AGGREGATE_MAX_SHIFT = 16

function bindMarkerActivation(
  button: HTMLButtonElement,
  onSelect: (event: MouseEvent) => void,
  signal: AbortSignal,
) {
  // 마커는 지도와 같이 움직여서, 마커 위에서 시작한 지도 끌기도 손을 떼면 같은 마커의 click이 된다.
  // 누른 곳에서 멀리 움직인 click은 끌기로 보고 선택하지 않는다.
  let pressPoint: { x: number; y: number } | null = null
  button.addEventListener('pointerdown', (event) => {
    pressPoint = { x: event.clientX, y: event.clientY }
  }, { signal })
  // Native keyboard clicks have no pointer coordinates for the SDK to process.
  button.addEventListener('click', (event) => {
    event.stopImmediatePropagation()
    const press = pressPoint
    pressPoint = null
    if (press && event.detail > 0 && Math.hypot(event.clientX - press.x, event.clientY - press.y) > DRAG_CLICK_TOLERANCE_PX) {
      return
    }
    onSelect(event)
  }, { capture: true, signal })
  const keepKeyboardOnMarker = (event: KeyboardEvent) => {
    // Preserve native Enter/Space activation and keep both phases off the map.
    event.stopPropagation()
  }
  button.addEventListener('keydown', keepKeyboardOnMarker, { signal })
  button.addEventListener('keyup', keepKeyboardOnMarker, { signal })
}

function aggregateMarkerButton(marker: NaverMapAggregateMarker) {
  const button = document.createElement('button')
  const label = document.createElement('span')
  const count = document.createElement('strong')
  button.type = 'button'
  button.className = 'housing-map-aggregate'
  button.dataset.aggregateMarkerId = marker.groupKey
  button.dataset.expansionZoom = String(marker.expansionZoom)
  button.dataset.groupKey = marker.groupKey
  button.dataset.mapAggregateMarker = 'true'
  button.dataset.nextStage = String(marker.nextStage)
  button.dataset.uniqueComplexCount = String(marker.uniqueComplexCount)
  button.setAttribute('aria-label', aggregateMarkerAriaLabel(marker))
  button.title = aggregateMarkerTitle(marker)
  label.className = 'housing-map-aggregate__label'
  // 작은 상자에서는 '은평구'의 '구'처럼 어디나 붙는 끝 글자를 뺀다.
  const { shortName, suffix } = aggregateMarkerName(marker)
  const ending = document.createElement('span')
  ending.textContent = suffix
  label.append(shortName, ending)
  count.className = 'housing-map-aggregate__count'
  count.textContent = String(marker.uniqueComplexCount)
  button.style.setProperty('--aggregate-width', `${aggregateMarkerSize(marker, false).width}px`)
  button.style.setProperty('--aggregate-small-width', `${aggregateMarkerSize(marker, true).width}px`)
  button.append(label, count)
  return button
}

function aggregateMarkerName({ groupLabel }: NaverMapAggregateMarker) {
  const [, shortName, suffix] = /^(.{2,}?)([시군구]?)$/.exec(groupLabel) ?? [null, groupLabel, '']
  return { shortName, suffix }
}

/** '대전·세종·충남'처럼 긴 이름만 글자 수만큼 넓힌다. */
function aggregateMarkerSize(marker: NaverMapAggregateMarker, small: boolean) {
  return small
    ? { width: Math.max(40, aggregateMarkerName(marker).shortName.length * 10 + 10), height: 36 }
    : { width: Math.max(60, marker.groupLabel.length * 11 + 12), height: 52 }
}

function aggregateMarkerAriaLabel(marker: NaverMapAggregateMarker) {
  return `${aggregateMarkerTitle(marker)}, 다음 지역 단계로 확대해서 보기`
}

function aggregateMarkerTitle(marker: NaverMapAggregateMarker) {
  return `${marker.groupLabel} ${marker.uniqueComplexCount}곳`
}

export interface MarkerInteractionGroup {
  deactivate: (() => void) | null
}

/** Mouse hover waits briefly so markers the cursor only passes over stay collapsed. */
export const MARKER_HOVER_DELAY_MS = 150
/** 카드를 하나 닫은 직후 옆 마커로 옮기면 기다리지 않고 바로 바꿔 보인다. */
const PREVIEW_HANDOFF_MS = 300
let previewClosedAt = -Infinity

// Focus restored by code (e.g. after a detail closes) expands a marker only when the
// last input was the keyboard, like :focus-visible, which jsdom cannot evaluate.
let lastInputWasKeyboard = true
let inputModalityTracked = false

function trackInputModality() {
  if (inputModalityTracked) return
  inputModalityTracked = true
  document.addEventListener('keydown', (event) => {
    if (!event.metaKey && !event.ctrlKey && !event.altKey) lastInputWasKeyboard = true
  }, true)
  document.addEventListener('pointerdown', () => { lastInputWasKeyboard = false }, true)
}

function bindMarkerHighlight(
  button: HTMLButtonElement,
  members: () => readonly NaverMapComplexMarker[],
  onPreview: (previewing: boolean) => void,
  onHighlight: (complexId: string | null) => void,
  signal: AbortSignal,
  previewScopeId: (() => string) | undefined,
  interactionGroup?: MarkerInteractionGroup,
) {
  trackInputModality()
  let focused = false
  let keyboardFocused = false
  let pointerInside = false
  let pointerShown = false
  let hoverTimer: number | null = null
  let directFocus = false
  let keyboardAt = -Infinity
  let previewTimer: number | null = null
  let previewing = false
  let highlightedId: string | null = null
  /** 묶음 상자는 단지 하나를 가리키지 않아 목록 강조와 단지 기록에서 뺀다. */
  const onlyComplexId = () => members().length === 1 ? members()[0].id : null
  const fallbackScope = createAnalyticsId()
  document.addEventListener('keydown', event => { if (event.key === 'Tab') keyboardAt = performance.now() }, { capture: true, signal })
  const clearPreview = () => { if (previewTimer !== null) window.clearTimeout(previewTimer); previewTimer = null }
  const clearHoverTimer = () => { if (hoverTimer !== null) window.clearTimeout(hoverTimer); hoverTimer = null }
  signal.addEventListener('abort', clearPreview, { once: true })
  signal.addEventListener('abort', clearHoverTimer, { once: true })
  function updatePreview() {
    if (!pointerInside && !directFocus) { clearPreview(); return }
    if (previewTimer !== null) return
    previewTimer = window.setTimeout(() => {
      previewTimer = null
      const complexId = onlyComplexId()
      if (complexId === null || signal.aborted || !button.isConnected || button.closest('[inert], [hidden], [aria-hidden="true"]') || document.visibilityState !== 'visible') return
      if ([...document.querySelectorAll('dialog[open], [role="dialog"][aria-modal="true"]')].some(dialog => !dialog.contains(button) && (dialog.getAttribute('aria-modal') !== 'false' || !dialog.classList.contains('housing-detail-layer')))) return
      captureProductEvent('map_marker_previewed', { complex_id: complexId, method: pointerInside ? 'pointer' : 'keyboard' }, { dedupeKey: `marker-preview:${previewScopeId?.() ?? fallbackScope}:${complexId}` })
    }, 500)
  }
  const updateHighlight = () => {
    const next = members().length > 0 && ((focused && keyboardFocused) || pointerShown)
    if (next !== previewing) {
      previewing = next
      if (next) openMarkerCard(button, members())
      else previewClosedAt = performance.now()
      button.classList.toggle('is-previewing', next)
      onPreview(next)
    }
    const nextId = next ? onlyComplexId() : null
    if (nextId !== highlightedId) {
      highlightedId = nextId
      onHighlight(nextId)
    }
    updatePreview()
  }
  const deactivate = () => {
    clearHoverTimer()
    focused = false
    keyboardFocused = false
    pointerInside = false
    pointerShown = false
    directFocus = false
    updateHighlight()
  }
  const refresh = () => {
    if (members().length === 0) deactivate()
    else if (previewing) openMarkerCard(button, members())
    updateHighlight()
  }
  const claim = () => {
    if (!interactionGroup || !isMobileViewport()) return
    if (interactionGroup.deactivate !== deactivate) interactionGroup.deactivate?.()
    interactionGroup.deactivate = deactivate
  }
  signal.addEventListener('abort', () => {
    if (interactionGroup?.deactivate === deactivate) interactionGroup.deactivate = null
  }, { once: true })
  // Touch and pen expand a marker only while pressed; they have no leave event to collapse it later.
  const isPress = (event: PointerEvent) => event.pointerType === 'touch' || event.pointerType === 'pen'
  button.addEventListener('pointerdown', (event) => {
    if (!isPress(event)) return
    claim()
    clearHoverTimer()
    if (press) return
    press = { id: event.pointerId, x: event.clientX, y: event.clientY }
    pointerInside = true
    // 지도를 끌거나 확대하려고 댄 손가락에는 카드가 비치지 않게, 잠깐 누르고 있을 때만 펼친다.
    startHover()
  }, { signal })
  // 누른 채 지도를 끌거나 두 손가락으로 확대하면 카드를 바로 접는다.
  let press: { id: number; x: number; y: number } | null = null
  const cancelPress = (event: PointerEvent) => {
    if (!press) return
    const moved = event.pointerId === press.id
      && Math.hypot(event.clientX - press.x, event.clientY - press.y) > DRAG_CLICK_TOLERANCE_PX
    if (event.type === 'pointerdown' ? event.pointerId === press.id : !moved) return
    press = null
    clearHoverTimer()
    pointerInside = false
    pointerShown = false
    updateHighlight()
  }
  window.addEventListener('pointerdown', cancelPress, { capture: true, signal })
  window.addEventListener('pointermove', cancelPress, { capture: true, signal })
  const releasePress = (event: PointerEvent) => {
    if (!isPress(event)) return
    press = null
    clearHoverTimer()
    pointerInside = false
    pointerShown = false
    updateHighlight()
  }
  button.addEventListener('pointerup', releasePress, { signal })
  button.addEventListener('pointercancel', releasePress, { signal })
  const startHover = () => {
    if (pointerShown || hoverTimer !== null) return
    hoverTimer = window.setTimeout(() => {
      hoverTimer = null
      pointerShown = pointerInside
      updateHighlight()
    }, performance.now() - previewClosedAt < PREVIEW_HANDOFF_MS ? 0 : MARKER_HOVER_DELAY_MS)
  }
  // Pointer events tell a real mouse apart from the mouse events a touch tap emulates.
  button.addEventListener('pointerenter', (event) => {
    if (event.pointerType !== 'mouse') return
    claim()
    pointerInside = true
    startHover()
    updateHighlight()
  }, { signal })
  button.addEventListener('pointerleave', (event) => {
    if (event.pointerType !== 'mouse') return
    clearHoverTimer()
    pointerInside = false
    pointerShown = false
    updateHighlight()
  }, { signal })
  button.addEventListener('focus', () => {
    claim()
    focused = true
    keyboardFocused = lastInputWasKeyboard
    directFocus = performance.now() - keyboardAt < 100
    updateHighlight()
  }, { signal })
  button.addEventListener('blur', () => {
    focused = false
    directFocus = false
    updateHighlight()
  }, { signal })
  return { isInteracting: () => focused || pointerInside, refresh }
}

export function clearMarkers(markers: readonly CreatedMarker[]) {
  markers.forEach(({ dispose, overlay }) => {
    dispose()
    overlay.setMap(null)
  })
}

export function applyMarkerPresentation(
  createdMarkers: readonly CreatedMarker[],
  markers: readonly NaverMapMarker[],
  zoom: number,
) {
  const selectedIds = new Set(
    markers.filter(({ selected }) => selected).map(({ id }) => id),
  )
  const highlightedIds = new Set(
    markers.filter(({ highlighted }) => highlighted).map(({ id }) => id),
  )
  spreadAggregateMarkers(createdMarkers, zoom)
  bundleCrowdedMarkers(createdMarkers, selectedIds, zoom)
  const ranks = stackingRanks(createdMarkers)
  createdMarkers.forEach((created) => {
    const { button, overlay, rendered, presentation } = created
    const selected = rendered.kind === 'complex'
      && selectedIds.has(rendered.marker.id)
    const highlighted = markerIsHighlighted(rendered, highlightedIds)
    const zIndex = markerZIndex(rendered, selected, highlighted) * RANK_SPAN + (ranks.get(created) ?? 0)
    if (presentation?.selected === selected
      && presentation.highlighted === highlighted
      && presentation.zIndex === zIndex) {
      return
    }
    if (presentation?.selected !== selected) {
      button.classList.toggle('is-selected', selected)
      if (created.members.length === 1) {
        button.setAttribute('aria-pressed', String(selected))
      }
    }
    if (presentation?.highlighted !== highlighted) {
      // 묶음에 들어간 단지도 자기 자리에 자기 카드를 연다.
      if (highlighted && rendered.kind === 'complex') openMarkerCard(button, [rendered.marker])
      button.classList.toggle('is-highlighted', highlighted)
    }
    if (presentation?.zIndex !== zIndex && !created.isInteracting()) {
      overlay.setZIndex(zIndex)
    }
    created.presentation = { selected, highlighted, zIndex }
  })
}

function markerIsHighlighted(
  marker: RenderedMarker,
  highlightedIds: ReadonlySet<string>,
) {
  if (marker.kind === 'aggregate') {
    return false
  }
  return highlightedIds.has(marker.marker.id)
}

// 겹친 마커의 순서는 지도 SDK가 마커를 만든 순서(나중에 만든 것이 위)를 따른다.
// 줌·이동으로 일부만 다시 만들면 순서가 뒤바뀌므로, 같은 층 안에서는 아래 규칙으로 순위를 매겨 고정한다.
const AGGREGATE_BAND = 0
const COMPLEX_BAND = 10
const HIGHLIGHTED_BAND = 20
const SELECTED_BAND = 30
const INTERACTING_BAND = 40
/** 한 층 안에 매길 수 있는 순위 수. 화면에 이보다 많은 마커가 뜨지 않는다. */
const RANK_SPAN = 100_000
const INTERACTING_Z_INDEX = INTERACTING_BAND * RANK_SPAN

function markerZIndex(marker: RenderedMarker, selected: boolean, highlighted: boolean) {
  if (selected) {
    return SELECTED_BAND
  }
  if (highlighted) {
    return HIGHLIGHTED_BAND
  }
  return marker.kind === 'aggregate' ? AGGREGATE_BAND : COMPLEX_BAND
}

/**
 * 지역 상자는 화면 안에서 모두 같은 모양이다. 서로 겹치면 비켜 놓고, 제자리에서 너무 멀어지면 모두 함께 작은 상자로 바꾼다.
 * 일부만 바꾸면 모양 차이가 뜻이 있는 구분처럼 읽힌다.
 */
function spreadAggregateMarkers(createdMarkers: readonly CreatedMarker[], zoom: number) {
  const aggregates = createdMarkers.filter(({ rendered }) => rendered.kind === 'aggregate')
  const spread = (small: boolean) => spreadBoxes(aggregates.flatMap(({ rendered }) => rendered.kind === 'aggregate' ? [{
    id: renderedMarkerId(rendered), latitude: rendered.marker.latitude, longitude: rendered.marker.longitude,
    ...aggregateMarkerSize(rendered.marker, small),
  }] : []), zoom)
  const roomy = spread(false)
  const small = [...roomy.values()].some(({ x, y }) => Math.hypot(x, y) > AGGREGATE_MAX_SHIFT)
  const shifts = small ? spread(true) : roomy
  shiftMarkers(aggregates, shifts)
  updateShapes(aggregates, ({ rendered, size }) => ({
    collapsed: small, size: rendered.kind === 'aggregate' ? aggregateMarkerSize(rendered.marker, small) : size,
  }))
}

function shiftMarkers(createdMarkers: readonly CreatedMarker[], shifts: ReturnType<typeof spreadBoxes>) {
  createdMarkers.forEach(({ button, rendered }) => {
    const shift = shifts.get(renderedMarkerId(rendered))
    button.style.translate = shift ? `${shift.x}px ${shift.y}px` : ''
  })
}

/**
 * 겹치는 단지는 한 상자로 묶고, 충분히 확대하면 묶지 않고 비켜 놓는다.
 * 고른 단지는 묶지 않고 늘 자기 상자로 맨 위에 둔다. 다른 상자는 그 아래에 깔릴 뿐 사라지지 않는다.
 */
function bundleCrowdedMarkers(createdMarkers: readonly CreatedMarker[], selectedIds: ReadonlySet<string>, zoom: number) {
  const complexes = createdMarkers.filter(({ rendered }) => rendered.kind === 'complex')
  const markers = complexes.flatMap(({ rendered }) => rendered.kind === 'complex' ? [rendered.marker] : [])
  const spread = isSpreadZoom(zoom)
  shiftMarkers(complexes, spread ? spreadBoxes(markers.map((marker) => ({
    id: marker.id, latitude: marker.latitude, longitude: marker.longitude, ...complexMarkerSize([marker]),
  })), zoom) : new Map())
  const alone = spread ? markers : markers.filter(({ id }) => selectedIds.has(id))
  const bundles = spread ? [] : bundleMarkers(
    markers.filter(({ id }) => !selectedIds.has(id)),
    zoom,
    // 선택이 풀린 단지는 새로 온 것으로 보아, 그동안 자리를 지킨 묶음을 밀어내지 않는다.
    new Set(complexes.filter(({ collapsed, presentation }) => !collapsed && presentation && !presentation.selected)
      .map(({ rendered }) => renderedMarkerId(rendered))),
    COMPLEX_BOX,
  )
  const membersByBox = new Map([...alone.map((marker) => [marker]), ...bundles].map((members) => [members[0].id, members]))
  const changed = complexes.filter((created) => {
    const members = membersByBox.get(renderedMarkerId(created.rendered)) ?? []
    if (members.length === created.members.length && members.every((member, index) => member === created.members[index])) return false
    created.members = members
    if (members.length > 0) showMarkerMembers(created.button, members)
    // 묶여 숨은 단지에는 초점도 가지 않는다.
    created.button.toggleAttribute('inert', members.length === 0)
    return true
  })
  updateShapes(changed, ({ members }) => members.length === 0
    ? { collapsed: true, size: { width: 0, height: 0 } }
    : { collapsed: false, size: complexMarkerSize(members) })
  changed.forEach(({ refreshPreview }) => refreshPreview())
}

function updateShapes(
  createdMarkers: readonly CreatedMarker[],
  shapeOf: (created: CreatedMarker) => { readonly collapsed: boolean, readonly size: MarkerSize },
) {
  const changed = createdMarkers.filter((created) => {
    const { collapsed, size } = shapeOf(created)
    if (created.collapsed === collapsed && created.size.width === size.width && created.size.height === size.height) return false
    created.collapsed = collapsed
    created.resize(size)
    // 새로 들어온 마커는 상자로 나왔다가 줄어들지 않고 처음부터 줄어든 모양으로 나온다.
    if (created.presentation === null) created.button.classList.toggle('is-collapsed', collapsed)
    return true
  })
  if (changed.length === 0) return
  // 다시 붙은 자리를 먼저 그리게 해야 모양이 끊기지 않고 이어서 바뀐다.
  void changed[0].button.offsetWidth
  changed.forEach(({ button, collapsed }) => button.classList.toggle('is-collapsed', collapsed))
}

/** 지역 묶음은 단지가 많은 곳을, 단지 마커는 남쪽(화면 아래)에 있는 것을 위에 둔다. */
function stackingRanks(createdMarkers: readonly CreatedMarker[]) {
  const ordered = [...createdMarkers].sort((left, right) =>
    compareStacking(left.rendered, right.rendered))
  return new Map(ordered.map((created, rank) => [created, rank]))
}

function compareStacking(left: RenderedMarker, right: RenderedMarker) {
  if (left.kind === 'aggregate' && right.kind === 'aggregate') {
    return left.marker.uniqueComplexCount - right.marker.uniqueComplexCount
      || right.marker.groupKey.localeCompare(left.marker.groupKey)
  }
  return right.marker.latitude - left.marker.latitude
    || renderedMarkerId(left).localeCompare(renderedMarkerId(right))
}

export function sameRenderedMarkers(
  current: readonly CreatedMarker[],
  next: readonly RenderedMarker[],
) {
  if (current.length !== next.length) {
    return false
  }
  return current.every(({ rendered }, index) =>
    renderedMarkerContentKey(rendered)
      === renderedMarkerContentKey(next[index]),
  )
}

export function readMarkerFocus(
  createdMarkers: readonly CreatedMarker[],
): MarkerFocusTarget | null {
  const focused = createdMarkers.find(
    ({ button }) => button === document.activeElement,
  )
  if (!focused) {
    return null
  }
  return {
    kind: focused.rendered.kind,
    id: renderedMarkerId(focused.rendered),
  }
}

export function restoreMarkerFocus(
  createdMarkers: readonly CreatedMarker[],
  focus: MarkerFocusTarget | null,
) {
  if (!focus) {
    return undefined
  }
  const target = findMarkerFocusTarget(createdMarkers, focus)
  return target && target.button !== document.activeElement
    ? window.setTimeout(() => target.button.focus({ preventScroll: true }))
    : undefined
}

function findMarkerFocusTarget(
  createdMarkers: readonly CreatedMarker[],
  focus: MarkerFocusTarget,
) {
  return createdMarkers.find(({ rendered }) =>
    rendered.kind === focus.kind && renderedMarkerId(rendered) === focus.id,
  )
}

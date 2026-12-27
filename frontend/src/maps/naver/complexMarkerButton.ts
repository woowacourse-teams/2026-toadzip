import type { MapMarkerAmount } from '../mapMarkerPresentation.ts'
import { isMobileViewport } from '../../design-system/useMobileViewport'
import { MISSING_DATA_LABEL } from '../../housing/missingData.ts'
import { splitComplexName } from '../../housing/complexName.ts'
import { hasMonthlyRent } from '../../housing/rentalTypeLabel.ts'
import type { NaverMapComplexMarker } from './naverMapTypes.ts'

/** 꼬리 끝까지의 높이. 지도 좌표는 꼬리 끝이 가리킨다. */
export const COMPLEX_MARKER_HEIGHT = 55
const PREVIEW_CARD_WIDTH = 232
const PREVIEW_CARD_GAP = 8
/** 위에 연 카드가 꼬리 끝에서 떨어진 거리 */
const PREVIEW_CARD_TAIL = 6
/** 모집하지 않는 단지는 지금 확인할 공고문이 없다. */
const missingLabel = (marker: NaverMapComplexMarker) => markerStatusLabel(marker) === null ? '정보 없음' : MISSING_DATA_LABEL
const missingAmount = (marker: NaverMapComplexMarker) => `금액 ${missingLabel(marker)}`
/** 묶음 카드에 이름을 적는 단지 수 */
const LISTED_MEMBERS = 5

/**
 * SDK 연결 없이도 서비스와 같은 마커 표시를 재사용한다.
 * 평소에는 상자(모집 상태 · 기관 유형 / 보증금·월세)만 보이고, 마우스를 올리면 꼬리 끝에서 단지 카드로 바뀐다.
 */
export function createComplexMarkerButton(marker: NaverMapComplexMarker): HTMLButtonElement {
  const button = document.createElement('button')
  button.type = 'button'
  button.className = markerClassName(marker)
  button.dataset.complexId = marker.id
  if (marker.applicationStatus) button.dataset.applicationStatus = marker.applicationStatus
  button.append(createNode('box'), createNode('tail'), createNode('card'))
  showMarkerMembers(button, [marker])
  fillMarkerCard(button, [marker])
  return button
}

/** 상자에 보일 단지를 바꾼다. 첫 단지가 이 마커의 단지이고, 둘 이상이면 묶음 상자로 보인다. */
export function showMarkerMembers(button: HTMLButtonElement, members: readonly NaverMapComplexMarker[]) {
  const { header, deposit, rest } = boxText(members)
  const price = createNode('price')
  if (deposit) price.append(createNode('deposit', deposit))
  price.append(rest)
  button.querySelector('.housing-map-marker__box')?.replaceChildren(createNode('header', header), price)
  button.style.setProperty('--marker-width', `${markerWidth(members)}px`)
  if (members.length === 1) {
    button.dataset.mapComplexMarker = 'true'
    button.setAttribute('aria-label', markerAriaLabel(members[0]))
    button.setAttribute('aria-pressed', String(button.classList.contains('is-selected')))
  } else {
    // 묶음은 단지 하나를 가리키지 않아 단지 호버 기록과 선택 상태에서 뺀다.
    delete button.dataset.mapComplexMarker
    button.setAttribute('aria-label', bundleAriaLabel(members))
    button.removeAttribute('aria-pressed')
  }
}

/** 글자가 잘리지 않는 상자 너비. 지도 SDK에 알려 주는 크기와 보이는 크기가 같아야 해서 미리 계산한다. */
export function markerWidth(members: readonly NaverMapComplexMarker[]) {
  const width = boxWidth(boxText(members))
  return members.length > 1 ? Math.min(width, bundleWidth(members[0])) : width
}

/** 묶음 상자가 넘지 않는 폭. 폭이 늘면 지도에 보이는 상자 수가 달라진다. */
function bundleWidth(marker: NaverMapComplexMarker) {
  return boxWidth({
    header: widestBundleTitle(markerStatusLabel(marker)),
    deposit: '',
    rest: marker.deposit === null ? missingAmount(marker) : '',
  })
}

/** 혼자일 때와 묶음일 때 가운데 넓은 쪽의 너비. 차지하는 자리가 묶인 수에 따라 달라지면 묶음이 이리저리 바뀐다. */
export function reservedMarkerWidth(marker: NaverMapComplexMarker) {
  return Math.max(markerWidth([marker]), bundleWidth(marker))
}

/** 제목이 상자 폭보다 이만큼(px) 길어도 좌우 안쪽 여백에 들어간다. */
const BUNDLE_TITLE_SLACK = 5

/** 묶음 상자에 미리 잡아 두는 폭만큼의 글자. 폭이 바뀌면 지도에 보이는 상자 수가 달라지므로, 이보다 긴 제목은 줄여 적는다. */
function widestBundleTitle(status: string | null) {
  return status === null ? '단지 999곳' : `${status} 포함 999곳`
}

function boxWidth({ header, deposit, rest }: ReturnType<typeof boxText>) {
  return Math.ceil(Math.max(76, textWidth(header, 12) + 21, textWidth(deposit, 16) + textWidth(rest, 13) + 21))
}

/** 카드를 열기 직전에 내용을 채우고 자리를 잡는다. */
export function openMarkerCard(button: HTMLButtonElement, members: readonly NaverMapComplexMarker[]) {
  fillMarkerCard(button, members)
  placeMarkerPreview(button)
}

/** 카드가 지도 밖이나 지도 위에 떠 있는 것 밑으로 들어가지 않게 밀고, 위가 좁으면 아래에 연다. */
export function placeMarkerPreview(button: HTMLButtonElement) {
  const card = button.querySelector<HTMLElement>('.housing-map-marker__card')
  const area = button.closest('.map-surface')?.getBoundingClientRect()
  if (!card || !area || area.width === 0) return
  const rect = button.getBoundingClientRect()
  const height = card.offsetHeight
  const center = rect.left + rect.width / 2
  const half = PREVIEW_CARD_WIDTH / 2 + PREVIEW_CARD_GAP
  // 닫히는 중인 패널이 지도를 다 덮고 있으면 피할 자리가 없으니 지도 폭만 본다.
  const panelRight = visibleLeft(button, area.left)
  const left = area.right - panelRight >= half * 2 ? panelRight : area.left
  const controls = mapControls(button)
  const roomBesideControls = controls !== null && controls.left - left >= half * 2
  // 낮은 화면은 버튼을 필터 줄 바로 아래에 늘어놓아, 옆이 좁으면 그 줄까지 피한다.
  const controlsAcrossTop = controls !== null && !roomBesideControls && controls.bottom < area.top + area.height / 2
  const top = Math.max(visibleTop(button, area.top), controlsAcrossTop ? controls.bottom : area.top)
  const above = rect.bottom - height >= top
  const atMarker = above ? rect.bottom - PREVIEW_CARD_TAIL - height : rect.bottom + PREVIEW_CARD_GAP
  const lowest = visibleBottom(area.bottom) - PREVIEW_CARD_GAP - height
  // 위아래가 모두 좁으면 이름이 있는 카드 위쪽이 보이게 한다.
  const cardTop = Math.max(above ? top : top + PREVIEW_CARD_GAP, Math.min(atMarker, lowest))
  const avoidsControls = roomBesideControls && cardTop < controls.bottom && cardTop + height > controls.top
  const right = avoidsControls ? controls.left : area.right
  const shift = Math.max(0, left + half - center) - Math.max(0, center - (right - half))
  button.style.setProperty('--marker-card-shift', `${Math.round(shift)}px`)
  button.style.setProperty('--marker-card-top', `${Math.round(cardTop - rect.top)}px`)
  button.dataset.cardSide = above ? 'above' : 'below'
}

function rectsOf(root: ParentNode | null, selector: string) {
  return [...root?.querySelectorAll(selector) ?? []]
    .map((element) => element.getBoundingClientRect()).filter(({ width }) => width > 0)
}

/** 지도 왼쪽을 덮은 목록·상세 패널의 오른쪽 끝 */
function visibleLeft(button: HTMLElement, left: number) {
  return Math.max(left, ...rectsOf(button.closest('.housing-explorer'), '.housing-results[aria-hidden="false"]:not([data-mobile]), .housing-detail-layer > aside').map(({ right }) => right))
}

/** 지도 위쪽 필터 줄의 아래 끝. PC와 모바일의 줄이 함께 있고 한쪽은 크기가 없다. */
function visibleTop(button: HTMLElement, top: number) {
  return Math.max(top, ...rectsOf(button.closest('.housing-explorer'), '.housing-map-filter [role="toolbar"]').map(({ bottom }) => bottom))
}

/** 지도 아래에 뜬 카드·안내·단지 요약·목록 시트의 위 끝. 지도 폭을 채우는 모바일에서만 피한다. */
function visibleBottom(bottom: number) {
  if (!isMobileViewport()) return bottom
  return Math.min(bottom, ...rectsOf(document, '[data-map-bottom-card], [data-install-card], [data-complex-summary], .housing-results[aria-hidden="false"][data-mobile]').map(({ top }) => top))
}

/** 현재 위치·확대·축소 버튼이 함께 차지한 자리 */
function mapControls(button: HTMLElement) {
  const rects = rectsOf(button.closest('.housing-explorer'), '[data-current-location-control], [data-map-zoom-controls]')
  return rects.length === 0 ? null : {
    left: Math.min(...rects.map(({ left }) => left)),
    top: Math.min(...rects.map(({ top }) => top)),
    bottom: Math.max(...rects.map(({ bottom }) => bottom)),
  }
}

/** 상자에 적을 글. 보증금만 크게 적는다. */
function boxText(members: readonly NaverMapComplexMarker[]) {
  const [marker] = members
  if (members.length > 1) {
    const lowest = lowestDeposit(members)
    return { header: bundleTitle(members), deposit: lowest ? `${amountText(lowest)}~` : '', rest: lowest ? '' : missingAmount(marker) }
  }
  return { header: headerText(marker), ...priceText(marker) }
}

function priceText(marker: NaverMapComplexMarker) {
  return marker.deposit === null && marker.monthlyRent === null
    ? { deposit: '', rest: missingAmount(marker) }
    : { deposit: amountText(marker.deposit), rest: rentText(marker) }
}

/** 첫 단지의 모집 상태가 묶음에서 가장 앞선다. 아래 금액이 그 단지들의 것임을 알 수 있게 나머지는 '외 N곳'으로 뗀다. */
function bundleTitle(members: readonly NaverMapComplexMarker[]) {
  const status = markerStatusLabel(members[0])
  if (status === null) return `단지 ${members.length}곳`
  const leading = members.filter((member) => markerStatusLabel(member) === status).length
  if (leading === members.length) return `${status} ${leading}곳`
  const title = `${status} ${leading}곳 외`
  const counted = `${title} ${members.length - leading}곳`
  return textWidth(counted, 12) <= textWidth(widestBundleTitle(status), 12) + BUNDLE_TITLE_SLACK ? counted : title
}

function bundleAriaLabel(members: readonly NaverMapComplexMarker[]) {
  const recruiting = ['접수중', '공고중'].flatMap((status) => {
    const count = members.filter((member) => markerStatusLabel(member) === status).length
    return count > 0 ? [`${status} ${count}곳`] : []
  })
  const lowest = lowestDeposit(members)
  return [`단지 ${members.length}곳`, ...recruiting,
    `${markerStatusLabel(members[0]) ? `${markerStatusLabel(members[0])} ` : ''}보증금 ${lowest ? `${amountText(lowest)}부터` : missingLabel(members[0])}`, '확대해서 보기'].join(', ')
}

/** 제목 맨 앞에 적은 상태의 단지 가운데에서만 고른다. 다른 단지의 금액을 모집 금액처럼 보이지 않는다. */
function lowestDeposit(members: readonly NaverMapComplexMarker[]) {
  const status = markerStatusLabel(members[0])
  return members.filter((member) => markerStatusLabel(member) === status).reduce<MapMarkerAmount | null>(
    (lowest, { deposit }) => depositOrder(deposit) < depositOrder(lowest) ? deposit : lowest, null)
}

const UNIT_WON = { 원: 1, 만: 10_000, 천: 10_000_000, 억: 100_000_000 }

/** 보증금이 낮은 순서. 짧은 표기로도 크기 순서는 같고, 모르는 금액은 맨 뒤다. */
function depositOrder(deposit: MapMarkerAmount | null) {
  return deposit === null ? Number.MAX_VALUE : Number(deposit.digits.replaceAll(',', '')) * UNIT_WON[deposit.unit]
}

function markerAriaLabel(marker: NaverMapComplexMarker) {
  return `${markerSummary(marker)}, 단지 상세 보기`
}

export function markerSummary(marker: NaverMapComplexMarker) {
  const metadata = marker.agencyName === MISSING_DATA_LABEL
    && marker.rentalTypeName === MISSING_DATA_LABEL
    ? `공급기관 및 임대유형 ${MISSING_DATA_LABEL}`
    : `${marker.agencyName} · ${marker.rentalTypeName}`
  return [
    marker.name,
    markerStatusLabel(marker),
    metadata,
    `전용면적 ${marker.exclusiveAreaLabel ?? MISSING_DATA_LABEL}`,
    `보증금 ${markerAmountSummary(marker, marker.deposit)}`,
    hasMonthlyRent(marker.rentalTypeName) ? `월세 ${markerAmountSummary(marker, marker.monthlyRent)}` : null,
  ].filter((part) => part !== null).join(', ')
}

function markerStatusLabel(marker: NaverMapComplexMarker) {
  return marker.applicationStatus === 'APPLYING'
    ? '접수중'
    : marker.applicationStatus === 'BEFORE_APPLICATION' ? '공고중' : null
}

function markerAmountSummary(marker: NaverMapComplexMarker, amount: MapMarkerAmount | null) {
  if (amount === null) return missingLabel(marker)
  return amount.isRange || amount.isSingle ? amount.exactLabel : `최소 ${amount.exactLabel}`
}

function fillMarkerCard(button: HTMLButtonElement, members: readonly NaverMapComplexMarker[]) {
  const card = button.querySelector('.housing-map-marker__card')
  // 단지 정보는 버튼의 접근성 이름이 이미 모두 읽어 준다.
  card?.setAttribute('aria-hidden', 'true')
  card?.replaceChildren(...members.length > 1
    ? [createNode('name', bundleTitle(members)), createBundleList(members)]
    : [createNode('name', members[0].name), createComplexInfo(members[0])])
}

/** 모집하는 단지, 보증금이 낮은 단지부터 적는다. 주소가 같은 단지는 이름도 같은 일이 많아 임대유형을 앞에 붙인다. */
function createBundleList(members: readonly NaverMapComplexMarker[]) {
  const listed = [...members].sort((left, right) => statusOrder(left) - statusOrder(right)
    || depositOrder(left.deposit) - depositOrder(right.deposit)).slice(0, LISTED_MEMBERS)
  const list = createNode('info')
  list.append(...listed.map((member) => {
    const { deposit, rest } = priceText(member)
    const type = member.rentalTypeLabel === MISSING_DATA_LABEL ? '' : `${member.rentalTypeLabel} `
    return createRow(`${type}${splitComplexName(member.name).name}`, deposit ? `${deposit}${rest}` : missingLabel(member))
  }))
  if (members.length > listed.length) list.append(createNode('row', `외 ${members.length - listed.length}곳`))
  return list
}

/** 접수중, 공고중, 모집하지 않는 단지 순서 */
export function statusOrder(marker: NaverMapComplexMarker) {
  return marker.applicationStatus === 'APPLYING' ? 0 : marker.applicationStatus === 'BEFORE_APPLICATION' ? 1 : 2
}

function createComplexInfo(marker: NaverMapComplexMarker) {
  const kind = createNode('kind')
  const labels = [marker.agencyLabel, marker.rentalTypeName].filter((label) => label !== MISSING_DATA_LABEL)
  kind.append(createNode('type', labels.join(' · ') || `기관·임대유형 ${MISSING_DATA_LABEL}`))
  const status = markerStatusLabel(marker)
  if (status) kind.append(createNode('status', status))
  const amounts = createNode('amounts')
  amounts.append(createAmountRow(marker, '보증금', marker.deposit))
  if (hasMonthlyRent(marker.rentalTypeName)) amounts.append(createAmountRow(marker, '월세', marker.monthlyRent))
  const body = createNode('info')
  body.append(kind, createNode('area', `전용 ${marker.exclusiveAreaLabel ?? MISSING_DATA_LABEL}`), amounts)
  return body
}

function createAmountRow(marker: NaverMapComplexMarker, label: string, amount: MapMarkerAmount | null) {
  return createRow(label, amount === null ? missingLabel(marker) : `${amount.exactLabel}${amount.isRange || amount.isSingle ? '' : '부터'}`)
}

function createRow(label: string, amount: string) {
  const row = createNode('row')
  row.append(createNode('label', label), createNode('amount', amount))
  return row
}

function headerText(marker: NaverMapComplexMarker) {
  const kind = [marker.agencyLabel, marker.rentalTypeLabel].filter((label) => label !== MISSING_DATA_LABEL).join(' ')
  return [markerStatusLabel(marker), kind || '유형 확인 필요'].filter(Boolean).join(' · ')
}

/** 장기전세는 월세가 없어 보증금만 적는다. */
function rentText(marker: NaverMapComplexMarker) {
  return hasMonthlyRent(marker.rentalTypeName) ? ` /${amountText(marker.monthlyRent)}` : ''
}

function amountText(amount: MapMarkerAmount | null) {
  return amount === null ? '-' : `${amount.digits}${amount.unit}`
}

/** Pretendard 굵은 글자의 폭을 넉넉하게 어림한다. */
function textWidth(text: string, size: number) {
  return [...text].reduce((width, character) => width + size * (
    /[가-힣]/.test(character) ? 0.9 : /\d/.test(character) ? 0.64 : /[A-Z]/.test(character) ? 0.7 : 0.34), 0)
}

function createNode(className: string, text = '') {
  const node = document.createElement('span')
  node.className = `housing-map-marker__${className}`
  if (text) node.textContent = text
  return node
}

function markerClassName(marker: NaverMapComplexMarker) {
  return [
    'housing-map-marker',
    marker.selected ? 'is-selected' : '',
    marker.highlighted ? 'is-highlighted' : '',
  ].filter(Boolean).join(' ')
}

/**
 * 창이 떠 있는 동안 브라우저의 뒤로 가기가 뒤 화면이 아니라 창에 먼저 듣게 한다.
 * 창 하나가 방문 기록을 한 칸 맡고, 안에 단계가 있는 창은 나아간 단계만큼 더 맡는다.
 * 창을 닫을 때는 칸을 그대로 두고, 다음에 뒤로 갈 때 멈추지 않고 지나간다.
 * 되돌아가기는 나중에 끝나므로, 닫자마자 되돌리면 그 사이 바뀐 주소(필터를 닫으며 누른 지도 마커)를 옛 주소로 덮는다.
 */
type HistoryState = { readonly idx?: number; readonly key?: string; readonly dialogSteps?: number } | null

interface OpenDialog {
  readonly steps: number
  readonly back: () => void
}

const open = new Map<object, OpenDialog>()
/** 로그인처럼 자기 주소가 있는 화면에 덮인 창. 덮인 동안에는 뒤로 가기를 받지 않는다. */
let covered: ReadonlySet<object> = new Set()
/** 라우터가 지금 보는 화면의 기록 */
let route = { state: null as HistoryState, url: '' }
/** 지금 서 있는 칸. 라우터의 기록 번호와, 그 위로 우리가 쌓은 칸 수 */
let position = positionOf(window.history.state)
let scheduled = false

/** 뒤로 가기로 닫을 창을 올린다. 단계가 바뀌면 다시 부른다. */
export function holdBack(dialog: object, back: () => void, steps = 1) {
  open.set(dialog, { steps, back })
  schedule()
}

export function releaseBack(dialog: object) {
  open.delete(dialog)
}

/** 라우터가 주소를 옮길 때마다 부른다. `over`는 보던 화면을 남겨 둔 채 그 위에 다른 화면을 열었는지다. */
export function noteRoute(over = false) {
  if (!over) covered = new Set()
  else if (covered.size === 0) covered = new Set(open.keys())
  const state: HistoryState = window.history.state
  if (position.index !== state?.idx) position = positionOf(state)
  // 같은 자리에서 주소만 바꾸면 라우터가 우리 칸 수를 지운다.
  else if (position.steps !== (state?.dialogSteps ?? 0)) window.history.replaceState({ ...state, dialogSteps: position.steps }, '')
  route = { state: window.history.state, url: window.location.href }
  // 창을 띄운 채 새 주소가 쌓였으면(필터에서 값을 골랐을 때) 그 위에 다시 칸을 맡는다.
  if (active().length > 0) schedule()
}

/** 지금 뒤로 가기를 받을 창 */
function active() {
  return [...open].flatMap(([dialog, entry]) => covered.has(dialog) ? [] : [entry])
}

function positionOf(state: HistoryState) {
  return { index: state?.idx, steps: state?.dialogSteps ?? 0 }
}

function schedule() {
  if (scheduled) return
  scheduled = true
  // 창에서 창으로 이어질 때 한 칸을 그대로 물려주도록, 닫고 여는 일이 끝난 뒤에 맞춘다.
  queueMicrotask(() => { scheduled = false; hold() })
}

/** 열린 창의 수만큼 칸을 쌓는다. 닫힌 창이 남긴 칸이 있으면 그것을 쓴다. */
function hold() {
  const state: HistoryState = window.history.state
  if (position.index !== state?.idx) position = positionOf(state)
  const wanted = active().reduce((sum, { steps }) => sum + steps, 0)
  while (position.steps < wanted) {
    position = { ...position, steps: position.steps + 1 }
    window.history.pushState({ ...state, dialogSteps: position.steps }, '')
  }
}

window.addEventListener('popstate', (event) => {
  const from = position
  const state: HistoryState = event.state
  position = positionOf(state)
  if (state?.idx !== route.state?.idx) return
  // 라우터의 주소는 그대로이므로 우리 칸 사이를 오간 것은 라우터에 알리지 않는다.
  event.stopImmediatePropagation()
  // 창이 떠 있는 동안 주소가 바뀌었으면 아래 칸에는 옛 주소가 남아 있다.
  if (state?.key !== route.state?.key) window.history.replaceState({ ...route.state, dialogSteps: position.steps }, '', route.url)
  const goingBack = position.steps < from.steps
  const top = active().at(-1)
  if (!top) window.history.go(goingBack ? -1 : 1)
  else if (goingBack) {
    top.back()
    // 닫지 않고 물어보는 창이면 칸을 다시 쌓는다.
    setTimeout(hold)
  }
}, { capture: true })

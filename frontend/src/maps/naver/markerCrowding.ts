/** 네이버 GL 지도에서 배율 0일 때 세계 한 변의 화면 길이(px) */
const WORLD_SIZE = 512
/** 상자 사이에 두는 틈(px) */
const GAP = 5
/** 비켜 놓은 상자 사이의 틈(px) */
const SPREAD_GAP = 3
/**
 * 이 배율부터는 묶지 않고 비켜 놓는다. 여기까지 확대해도 겹치는 단지는 거의 모두 주소가 같아(공급유형만 다름) 더 확대해도 갈라지지 않고,
 * 많아야 서너 곳이라 상자 하나 높이 안에서 비켜 놓을 수 있다.
 */
export const SPREAD_ZOOM = 17
/** 카메라 이동이 끝난 배율은 요청한 값과 조금 다를 수 있다. */
const ZOOM_TOLERANCE = 0.01

interface MapPlace {
  readonly id: string
  readonly latitude: number
  readonly longitude: number
}

/** 지도 좌표를 아래 가운데로 가리키는 상자 */
export interface MarkerBox<T> {
  readonly height: number
  /** 이 마커의 상자가 혼자이든 묶음이든 차지할 폭 */
  readonly width: (marker: T) => number
  /** 자리를 먼저 가질 순서. 작을수록 먼저다. */
  readonly priority: (marker: T) => number
}

interface Point { readonly x: number, readonly y: number }
interface Rect { readonly left: number, readonly top: number, readonly right: number, readonly bottom: number }

export function isSpreadZoom(zoom: number) {
  return zoom >= SPREAD_ZOOM - ZOOM_TOLERANCE
}

/**
 * 상자가 겹치는 마커를 한 상자로 묶는다. 상자는 묶음의 첫 마커 자리에 놓이고, 첫 마커는 묶음에서 순서가 가장 앞선다.
 * 이미 상자이던 마커가 같은 순서 안에서는 자리를 지켜, 지도를 조금 움직여도 묶음이 바뀌지 않는다.
 */
export function bundleMarkers<T extends MapPlace>(
  markers: readonly T[],
  zoom: number,
  shownAsBox: ReadonlySet<string>,
  box: MarkerBox<T>,
): readonly (readonly T[])[] {
  const placed = [...markers].sort((left, right) => box.priority(left) - box.priority(right)
    || Number(shownAsBox.has(right.id)) - Number(shownAsBox.has(left.id))
    || left.id.localeCompare(right.id)).map((marker) => {
    const { x, y } = worldPixel(marker.latitude, marker.longitude, zoom)
    const half = box.width(marker) / 2
    return { marker, x, y, rect: { left: x - half, right: x + half, top: y - box.height, bottom: y }, members: [marker] }
  })
  const boxes: typeof placed = []
  const crowded: typeof placed = []
  for (const place of placed) {
    (boxes.some(({ rect }) => overlaps(rect, place.rect)) ? crowded : boxes).push(place)
  }
  // 상자 자리를 모두 정한 뒤 가장 가까운 상자에 묶어야, 상자가 그대로면 묶음도 그대로다.
  for (const place of crowded) {
    const distance = ({ x, y }: Point) => Math.hypot(x - place.x, y - place.y)
    boxes.filter(({ marker, rect }) => overlaps(rect, place.rect) && box.priority(marker) <= box.priority(place.marker))
      .reduce((nearest, other) => distance(other) < distance(nearest) ? other : nearest)
      .members.push(place.marker)
  }
  return boxes.map(({ members }) => members)
}

/** 묶음이 둘 이상으로 갈라지는 배율. 한 단계 넘게는 늘 확대하고, 주소가 같아 갈라지지 않으면 비켜 놓는 배율까지 간다. */
export function bundleSplitZoom<T extends MapPlace>(members: readonly T[], zoom: number, box: MarkerBox<T>) {
  for (let next = zoom + 1; next < SPREAD_ZOOM; next += 0.5) {
    if (bundleMarkers(members, next, new Set([members[0].id]), box).length > 1) return next
  }
  return SPREAD_ZOOM
}

export interface SpreadBox extends MapPlace {
  readonly width: number
  readonly height: number
}

const SPREAD_ROUNDS = 80

/**
 * 겹친 상자를 서로 반씩 밀어내기를 되풀이한다. 북쪽 구가 남쪽 구 아래로 가지 않게 원래 놓인 방향으로만 민다.
 * 제자리에서 옮겨 놓을 거리(px)를 돌려주고, 겹치지 않은 상자는 넣지 않는다.
 */
export function spreadBoxes(markers: readonly SpreadBox[], zoom: number): ReadonlyMap<string, Point> {
  const boxes = markers.map((marker) => {
    const start = worldPixel(marker.latitude, marker.longitude, zoom)
    return { id: marker.id, width: marker.width, height: marker.height, start, x: start.x, y: start.y }
  }).sort((left, right) => left.id.localeCompare(right.id))
  for (let round = 0, moved = true; moved && round < SPREAD_ROUNDS; round += 1) {
    moved = false
    boxes.forEach((box, index) => {
      for (const other of boxes.slice(index + 1)) {
        const width = (box.width + other.width) / 2 + SPREAD_GAP
        const height = (box.height + other.height) / 2 + SPREAD_GAP
        if (width - Math.abs(other.x - box.x) <= 0.5 || height - Math.abs(other.y - box.y) <= 0.5) continue
        moved = true
        const east = other.start.x - box.start.x
        const south = other.start.y - box.start.y
        if (Math.abs(east) / width > Math.abs(south) / height) {
          const push = ((east < 0 ? -width : width) - (other.x - box.x)) / 2
          box.x -= push
          other.x += push
        } else {
          const push = ((south < 0 ? -height : height) - (other.y - box.y)) / 2
          box.y -= push
          other.y += push
        }
      }
    })
  }
  return new Map(boxes.filter(({ start, x, y }) => Math.hypot(x - start.x, y - start.y) >= 0.5)
    .map(({ id, start, x, y }) => [id, { x: Math.round(x - start.x), y: Math.round(y - start.y) }]))
}

function worldPixel(latitude: number, longitude: number, zoom: number) {
  const size = WORLD_SIZE * 2 ** zoom
  const sine = Math.sin(latitude * Math.PI / 180)
  return {
    x: (longitude / 360 + 0.5) * size,
    y: (0.5 - Math.log((1 + sine) / (1 - sine)) / (4 * Math.PI)) * size,
  }
}

function overlaps(left: Rect, right: Rect) {
  return left.left < right.right + GAP && right.left < left.right + GAP
    && left.top < right.bottom + GAP && right.top < left.bottom + GAP
}

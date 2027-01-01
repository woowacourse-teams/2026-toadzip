import { useEffect, useId, useLayoutEffect, useRef, useState, type CSSProperties, type KeyboardEvent } from 'react'
import { createPortal } from 'react-dom'
import { Icon } from '../../design-system/components/Icon.tsx'
import { IconButton } from '../../design-system/components/IconButton.tsx'
import { RequestError } from '../../design-system/components/RequestError.tsx'
import { closeDialog, showDialog } from '../../design-system/exitMotion.ts'
import { formatAreaWithPyeong, formatHousingArea } from '../../housing/housingArea.ts'
import { toHttpUrl } from '../../housing/httpUrl.ts'
import type { ComplexFloorPlan, ComplexFloorPlanSource } from '../../housing/publicHousing.ts'
import { formatRentalConditionDate } from '../complexes/complexDetailPresentation.ts'
import chipStyles from '../detail/ChoiceChips.module.css'
import { DetailCloseButton } from '../detail/DetailPrimitives.tsx'
import { useDelayedIndicator } from '../results/useDelayedIndicator.ts'
import { floorPlanLabel } from './floorPlanLabel.ts'
import { useImageZoom } from './useImageZoom.ts'
import styles from './FloorPlanViewer.module.css'

export interface FloorPlanHousingType {
  readonly housingTypeId: string
  readonly exclusiveArea: number | null
  /** 공고가 단지와 다르게 적은 주택형 이름. 단지에는 '26'만 있어도 공고는 '26A'를 모집한다. */
  readonly noticeName?: string
}

const OPEN_DATA = 'OPEN_DATA'
const AGENCY_SITES: Readonly<Record<string, string>> = { LH: 'LH청약플러스', GH: 'GH주택청약센터' }

/** 창에 띄운 그림. 그림이 바뀔 때마다 `turn`이 늘고, 앞 그림은 새 그림이 나올 때까지 남는다. */
interface Picture {
  readonly turn: number
  readonly index: number
  // 투시도가 없는 주택형을 거쳐도 고른 쪽을 기억한다.
  readonly prefersPerspective: boolean
  readonly leaving: LeavingPicture | null
}

interface LeavingPicture {
  readonly turn: number
  readonly src: string
  readonly transform: string
  /** 손가락으로 밀어 넘긴 쪽. 단추로 바꾸었으면 0이다. */
  readonly direction: 1 | -1 | 0
}

/** 단지의 평면도를 한 장씩 크게 보는 창. 주택형을 바꿔도 그림 칸과 단추의 자리는 그대로다. */
export function FloorPlanViewer({ plans, initialIndex, complexName, housingTypes, onClose }: {
  readonly plans: readonly ComplexFloorPlan[]
  readonly initialIndex: number
  readonly complexName: string
  /** 면적을 아는 주택형 */
  readonly housingTypes: readonly FloorPlanHousingType[]
  readonly onClose: () => void
}) {
  const [{ turn, index, prefersPerspective, leaving }, setPicture] = useState<Picture>({ turn: 0, index: initialIndex, prefersPerspective: false, leaving: null })
  const [settled, setSettled] = useState<{ readonly turn: number, readonly loaded: boolean } | null>(null)
  const dialogRef = useRef<HTMLDialogElement>(null)
  const chipsRef = useRef<HTMLDivElement>(null)
  const canvasRef = useRef<HTMLDivElement>(null)
  const titleId = useId()
  const descriptionId = useId()

  const plan = plans[index]!
  const { name, note } = floorPlanLabel(plan)
  // '26.85㎡'처럼 이름이 곧 면적이면 제목 아래에서 되풀이하지 않는다.
  const area = areaOf(plan, housingTypes)
  const kind = prefersPerspective && plan.perspectiveImageUrl !== null ? '투시도' : '평면도'
  const src = imageOf(plan, prefersPerspective)
  const status = settled?.turn !== turn ? 'loading' : settled.loaded ? 'loaded' : 'failed'
  const showsLoading = useDelayedIndicator(status === 'loading') && status === 'loading'
  const shown = status === 'loaded'
  const failed = status === 'failed'
  const zoom = useImageZoom(turn, { canSwipe: (direction) => plans[index + direction] !== undefined, onSwipe: (direction) => show({ index: index + direction }, direction) })
  const sourceUrl = toHttpUrl(plan.source.url)

  useLayoutEffect(() => {
    const trigger = document.activeElement
    const dialog = dialogRef.current
    showDialog(dialog)
    return () => {
      closeDialog(dialog)
      if (trigger instanceof HTMLElement && trigger.isConnected) trigger.focus({ preventScroll: true })
    }
  }, [])

  const firstReveal = useRef(true)
  useEffect(() => {
    reveal(chipsRef.current?.children[index], firstReveal.current ? 'instant' : 'smooth')
    firstReveal.current = false
  }, [index])

  // 옆 주택형으로 넘길 때 기다리지 않게 미리 받는다.
  const neighbours = [plans[index - 1], plans[index + 1]].flatMap((neighbour) => neighbour ? [imageOf(neighbour, prefersPerspective)] : []).join('\n')
  useEffect(() => {
    if (!shown || neighbours === '') return
    const images = neighbours.split('\n').map((url) => {
      const image = new Image()
      image.referrerPolicy = 'no-referrer'
      image.src = url
      return image
    })
    return () => { for (const image of images) image.src = '' }
  }, [neighbours, shown])

  function show(next: Partial<Pick<Picture, 'index' | 'prefersPerspective'>>, direction: LeavingPicture['direction'] = 0) {
    const picture = { index, prefersPerspective, ...next }
    // 같은 그림이면 보던 자리와 배율을 그대로 둔다.
    if (imageOf(plans[picture.index]!, picture.prefersPerspective) === src) setPicture({ ...picture, turn, leaving })
    else setPicture({ ...picture, turn: turn + 1, leaving: shown ? { turn, src, transform: zoom.transform, direction } : null })
  }

  function retry() {
    canvasRef.current?.focus()
    setPicture({ index, prefersPerspective, turn: turn + 1, leaving: null })
  }

  function handleKeyDown(event: KeyboardEvent) {
    event.stopPropagation()
    if (event.altKey || event.ctrlKey || event.metaKey) return
    const chips = chipsRef.current
    const choosing = chips?.contains(event.target as Node) === true
    if (zoom.canZoomOut && !choosing) {
      if (zoom.panByKey(event.key)) event.preventDefault()
      return
    }
    const next = event.key === 'ArrowRight' ? index + 1 : event.key === 'ArrowLeft' ? index - 1 : index
    if (next === index || !plans[next]) return
    event.preventDefault()
    show({ index: next })
    if (choosing) (chips.children[next] as HTMLElement).focus({ preventScroll: true })
  }

  return createPortal(
    <dialog ref={dialogRef} className={styles.dialog} aria-labelledby={titleId} aria-describedby={descriptionId}
      onCancel={(event) => { event.preventDefault(); onClose() }}
      onKeyDown={handleKeyDown}
      onClick={(event) => {
        if (event.target !== event.currentTarget) return
        const { left, right, top, bottom } = event.currentTarget.getBoundingClientRect()
        if (event.clientX < left || event.clientX > right || event.clientY < top || event.clientY > bottom) onClose()
      }}>
      <header className={styles.header}>
        <div aria-live="polite" aria-atomic="true">
          <h2 id={titleId}>{name} {kind}</h2>
          <p id={descriptionId}>{[area.startsWith(`${name} · `) ? area.slice(name.length + 3) : area, note, complexName].filter(Boolean).join(' · ')}</p>
        </div>
        <DetailCloseButton label={`${kind} 닫기`} onClose={onClose} />
      </header>
      {plans.length > 1 && <div ref={chipsRef} className={`${chipStyles.chips} ${styles.types}`} role="group" aria-label="주택형">
        {plans.map((choice, planIndex) => {
          const label = floorPlanLabel(choice)
          return <button key={`${planIndex}-${choice.typeName}`} type="button" aria-pressed={planIndex === index} onClick={() => show({ index: planIndex })}
            onFocus={(event) => reveal(event.currentTarget, 'smooth')}>{label.name}{label.note && <> <small>{label.note}</small></>}</button>
        })}
      </div>}
      <div ref={canvasRef} className={styles.canvas} aria-busy={status === 'loading'} tabIndex={-1}>
        {!failed && <div {...zoom.stageProps} className={styles.stage} data-zoomed={zoom.canZoomOut || undefined}
          role="group" aria-label={kind} tabIndex={zoom.canZoomOut ? 0 : -1}>
          {leaving && <img key={leaving.turn} src={leaving.src} alt="" referrerPolicy="no-referrer" draggable={false}
            data-leaving={leaving.direction === 0 ? 'fade' : 'slide'} data-gone={shown || showsLoading || undefined}
            style={{ transform: leaving.transform, '--floor-plan-slide': -leaving.direction } as CSSProperties} />}
          <img key={turn} ref={zoom.imageRef} src={src} alt={`${complexName} ${plan.typeName} ${kind}`}
            referrerPolicy="no-referrer" draggable={false} data-shown={shown || undefined} data-eased={zoom.eased || undefined}
            style={{ transform: zoom.transform, '--floor-plan-slide': leaving?.direction ?? 0 } as CSSProperties}
            onLoad={() => setSettled({ turn, loaded: true })} onError={() => setSettled({ turn, loaded: false })} />
        </div>}
        {showsLoading && <p className={styles.message} role="status">{kind} 불러오는 중</p>}
        {failed && <div className={styles.message}>
          <RequestError title={`${kind}를 불러오지 못했어요.`} onRetry={retry} />
        </div>}
      </div>
      <footer className={styles.footer} data-reserves-kind={plans.some(({ perspectiveImageUrl }) => perspectiveImageUrl !== null) || undefined}>
        {plan.perspectiveImageUrl !== null && <div className={styles.kinds} role="group" aria-label="도면 종류">
          <button type="button" aria-pressed={!prefersPerspective} onClick={() => show({ prefersPerspective: false })}>평면도</button>
          <button type="button" aria-pressed={prefersPerspective} onClick={() => show({ prefersPerspective: true })}>투시도</button>
        </div>}
        <div className={styles.zoom}>
          <IconButton label="축소" size="lg" aria-disabled={!shown || !zoom.canZoomOut} onClick={zoom.zoomOut}><Icon name="minus" /></IconButton>
          <IconButton label="확대" size="lg" aria-disabled={!shown || !zoom.canZoomIn} onClick={zoom.zoomIn}><Icon name="plus" /></IconButton>
        </div>
        <p className={styles.source}>
          <span>{sourceLabel(plan.source)}</span>
          {sourceUrl && <a href={sourceUrl} target="_blank" rel="noopener noreferrer" aria-label={`${sourceLinkLabel(plan.source)}, 새 창`}>{sourceLinkLabel(plan.source)}</a>}
        </p>
      </footer>
    </dialog>, document.body,
  )
}

function imageOf({ imageUrl, perspectiveImageUrl }: ComplexFloorPlan, prefersPerspective: boolean) {
  return prefersPerspective && perspectiveImageUrl !== null ? perspectiveImageUrl : imageUrl
}

/** 고른 주택형이 고르기 줄에 다 보이게 한다. 이미 보이면 움직이지 않는다. */
function reveal(chip: Element | undefined, behavior: 'instant' | 'smooth') {
  const still = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  chip?.scrollIntoView?.({ block: 'nearest', inline: 'nearest', behavior: still ? 'instant' : behavior })
}

/** 어느 주택형인지 확인되지 않은 평면도는 이름이 면적처럼 보여도('22평') 면적을 짐작하지 않는다. */
function areaOf({ exclusiveArea: writtenArea, housingTypeIds }: ComplexFloorPlan, housingTypes: readonly FloorPlanHousingType[]) {
  if (writtenArea !== null) return formatAreaWithPyeong(writtenArea)
  const areas = [...new Set(housingTypes.flatMap(({ housingTypeId, exclusiveArea }) =>
    exclusiveArea !== null && housingTypeIds.includes(housingTypeId) ? [exclusiveArea] : []))]
  if (housingTypeIds.length === 0 || areas.length > 2) return '전용면적은 공고문에서 확인'
  return areas.length === 1 ? formatAreaWithPyeong(areas[0]!) : areas.map((area) => formatHousingArea(area)).join(', ')
}

function sourceLabel(source: ComplexFloorPlanSource) {
  const publisher = source.kind === OPEN_DATA ? source.agency : AGENCY_SITES[source.agency] ?? source.agency
  return [publisher, formatRentalConditionDate(source.publishedDate), sourceNoun(source)].filter(Boolean).join(' ')
}

function sourceNoun({ kind }: ComplexFloorPlanSource) {
  return kind === OPEN_DATA ? '공공데이터' : '공고'
}

/** 공공데이터 쪽에는 공고 원문이 아니라 내려받을 자료가 있다. */
function sourceLinkLabel({ kind }: ComplexFloorPlanSource) {
  return kind === OPEN_DATA ? '공공데이터 보기' : '공고 원문 보기'
}

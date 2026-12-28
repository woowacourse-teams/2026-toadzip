import { Button } from '../../design-system/components/Button'
import { useEffect, useRef, type KeyboardEvent, type ReactNode } from 'react'
import { DetailCloseButton } from './DetailPrimitives.tsx'

export type DetailStatus = 'closed' | 'loading' | 'ready' | 'not-found' | 'error'

interface HousingDetailStatePanelProps {
  readonly returnToMyPage?: boolean
  readonly kind: 'complex' | 'announcement'
  readonly id: string | null
  readonly status: DetailStatus
  readonly errorMessage: string | null
  readonly backButton?: ReactNode
  readonly onClose: () => void
  readonly onRetry: () => void
}

const DETAIL_LABELS = {
  complex: {
    name: '단지',
    notFoundHeading: '단지를 찾을 수 없어요.',
  },
  announcement: {
    name: '공고',
    notFoundHeading: '공고를 찾을 수 없어요.',
  },
} as const

export function HousingDetailStatePanel({
  kind, id, status, errorMessage, backButton, onClose, onRetry, returnToMyPage,
}: HousingDetailStatePanelProps) {
  const panelRef = useRef<HTMLElement>(null)
  const labels = DETAIL_LABELS[kind]
  const heading = status === 'loading'
    ? `${labels.name} 정보 불러오는 중`
    : status === 'not-found'
      ? labels.notFoundHeading
      : `${labels.name} 정보를 불러오지 못했어요.`

  useEffect(() => {
    panelRef.current?.focus({ preventScroll: true })
  }, [id, status])

  function handleKeyDown(event: KeyboardEvent<HTMLElement>) {
    if (event.key !== 'Escape') return
    event.stopPropagation()
    onClose()
  }

  return (
    <aside ref={panelRef} className="housing-detail-state"
      aria-label={`${labels.name} 상세 정보`} tabIndex={-1} onKeyDown={handleKeyDown}>
      {/* 불러오는 중·오류에는 내부 ID 같은 임시 제목을 보이지 않고 뒤로·닫기만 둔다. */}
      <header>
        {backButton}
        <DetailCloseButton label={`${labels.name} 상세 닫기`} onClose={onClose} returnToMyPage={returnToMyPage} />
      </header>
      <div className="housing-detail-state__content" role={status === 'loading' ? 'status' : 'alert'}>
        <strong>{heading}</strong>
        {status === 'error' && <><span>{errorMessage ?? '잠시 후 다시 시도해 주세요.'}</span><Button onClick={onRetry}>다시 시도</Button></>}
      </div>
    </aside>
  )
}

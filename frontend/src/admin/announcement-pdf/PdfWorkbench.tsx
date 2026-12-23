import { useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import { usePdfNumberPick } from './usePdfNumberPick'
import styles from './PdfCorrection.module.css'

const minimum = 30
const maximum = 60
const initial = 42

/** 준비와 검토 사이에 뷰어를 다시 만들지 않아 읽던 쪽과 패널 너비가 유지된다. 공고문에서 누른 수는 고르던 숫자 칸에 알린다. */
export function PdfWorkbench({ pdf, onReturnFocus, children }: { pdf: ReactNode; onReturnFocus: (input: HTMLInputElement) => void; children: ReactNode }) {
  const root = useRef<HTMLDivElement>(null)
  usePdfNumberPick(root, onReturnFocus)
  const [width, setWidth] = useState(initial)
  function resize(value: number) {
    setWidth(Math.max(minimum, Math.min(maximum, Math.round(value))))
  }
  function move(event: KeyboardEvent) {
    switch (event.key) {
      case 'ArrowLeft': resize(width - 2); break
      case 'ArrowRight': resize(width + 2); break
      case 'Home': resize(minimum); break
      case 'End': resize(maximum); break
      case 'Enter': resize(initial); break
      default: return
    }
    event.preventDefault()
  }
  return <div ref={root} className={styles.workbench} style={{ gridTemplateColumns: `minmax(0, ${width}fr) 16px minmax(0, ${100 - width}fr)` }}>
    {pdf}
    <div role="separator" aria-label="PDF 폭 조절" aria-orientation="vertical" aria-valuemin={minimum}
      aria-valuemax={maximum} aria-valuenow={width} aria-valuetext={`PDF ${width}%`} tabIndex={0}
      className={styles.divider} title="드래그 또는 좌우 방향키로 폭 조절 · 두 번 클릭하면 초기화"
      onKeyDown={move} onDoubleClick={() => resize(initial)}
      onPointerDown={event => {
        if (event.button === 0) event.currentTarget.setPointerCapture(event.pointerId)
      }}
      onPointerMove={event => {
        const handle = event.currentTarget
        if (!handle.hasPointerCapture(event.pointerId)) return
        const area = handle.parentElement!.getBoundingClientRect()
        resize(100 * (event.clientX - area.left - handle.offsetWidth / 2) / (area.width - handle.offsetWidth))
      }} />
    {children}
  </div>
}

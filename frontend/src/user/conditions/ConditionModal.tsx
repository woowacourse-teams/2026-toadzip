import { useEffect, useLayoutEffect, useRef, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import styles from './ConditionModal.module.css'
import { holdBack } from '../../design-system/dialogBack'
import { closeDialog, showDialog } from '../../design-system/exitMotion'

/**
 * 휴대폰 자판은 창 위에 겹쳐 뜬다. 가려진 위아래를 창 안쪽 여백으로 비워, 답할 칸과 버튼이 보이는 자리에 남게 한다.
 * 손가락으로 확대한 화면에서는 보이는 넓이가 자판과 상관없이 줄어드므로 그대로 둔다.
 */
function keepAboveKeyboard(dialog: HTMLDialogElement): () => void {
  const viewport = window.visualViewport
  if (!viewport) return () => {}
  const fit = () => {
    const zoomed = viewport.scale > 1
    const top = zoomed ? 0 : viewport.offsetTop
    // 바닥에 붙은 시트는 창의 높이가 화면보다 낮으므로 창의 아래 끝이 가려진 만큼을 잰다.
    const bottom = zoomed ? 0 : Math.max(0, dialog.getBoundingClientRect().bottom - top - viewport.height)
    dialog.style.setProperty('--covered-top', `${top}px`)
    dialog.style.setProperty('--covered-bottom', `${bottom}px`)
  }
  const resize = () => {
    fit()
    const focused = document.activeElement
    if (focused instanceof HTMLInputElement && dialog.contains(focused)) focused.scrollIntoView({ block: 'nearest' })
  }
  viewport.addEventListener('resize', resize)
  viewport.addEventListener('scroll', fit)
  return () => {
    viewport.removeEventListener('resize', resize)
    viewport.removeEventListener('scroll', fit)
  }
}

/** 화면 위에 뜨는 창. 열 때 제목으로 초점을 옮기고 닫으면 원래 자리로 돌려준다. */
export function ConditionModal({ labelledBy, describedBy, variant, role, onCancel, stepsTaken = 0, onStepBack, children, focusRef }: {
  readonly labelledBy: string
  readonly describedBy?: string
  /** full: 처음 입력·전체 수정 · sheet: 부분 입력·유도 · confirm: 확인 */
  readonly variant: 'full' | 'sheet' | 'confirm'
  readonly role?: 'dialog' | 'alertdialog'
  readonly onCancel: () => void
  /** 창을 연 뒤 나아간 질문 수. 뒤로 가기는 이만큼 앞 질문으로 가고 나서 창을 닫는다. */
  readonly stepsTaken?: number
  readonly onStepBack?: () => void
  readonly children: ReactNode
  readonly focusRef?: React.RefObject<HTMLElement | null>
}) {
  const dialogRef = useRef<HTMLDialogElement>(null)
  useLayoutEffect(() => {
    const previous = document.activeElement
    const dialog = dialogRef.current
    showDialog(dialog)
    focusRef?.current?.focus({ preventScroll: true })
    return () => {
      closeDialog(dialog)
      const restore = () => { if (previous instanceof HTMLElement && previous.isConnected) previous.focus({ preventScroll: true }) }
      restore()
      // 위에 확인 창이 떠 있는 동안에는 뒤 화면이 초점을 받지 못한다. 함께 닫히면 모두 닫힌 뒤에 돌려준다.
      queueMicrotask(() => { if (document.activeElement === document.body) restore() })
    }
  }, [focusRef])
  const backRef = useRef(onCancel)
  useEffect(() => { backRef.current = stepsTaken > 0 && onStepBack ? onStepBack : onCancel })
  const stepped = Boolean(onStepBack)
  useEffect(() => {
    // Android Chrome은 뒤로 가기를 창의 cancel로 바꿔 단계를 건너뛴다. 휴대폰에서는 방문 기록으로만 받는다.
    if (stepped && window.matchMedia?.('(pointer: coarse)').matches) dialogRef.current?.setAttribute('closedby', 'none')
  }, [stepped])
  useEffect(() => (variant !== 'confirm' && dialogRef.current ? keepAboveKeyboard(dialogRef.current) : undefined), [variant])
  useEffect(() => { if (dialogRef.current) holdBack(dialogRef.current, () => backRef.current(), 1 + stepsTaken) }, [stepsTaken])
  return createPortal(
    <dialog ref={dialogRef} role={role} aria-labelledby={labelledBy} aria-describedby={describedBy} className={`${styles.dialog} ${styles[variant]} ph-no-capture`}
      // React는 cancel을 바깥 창에도 전달한다. 멈추지 않으면 확인 창을 닫자마자 바깥 창이 다시 묻는다.
      onCancel={(event) => { event.preventDefault(); event.stopPropagation(); onCancel() }}
      onKeyDown={(event) => event.stopPropagation()}>
      {children}
    </dialog>,
    document.body,
  )
}

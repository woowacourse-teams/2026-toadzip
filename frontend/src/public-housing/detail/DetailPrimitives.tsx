import styles from './DetailPrimitives.module.css'

interface DetailCloseButtonProps {
  readonly returnToMyPage?: boolean
  readonly label: string
  readonly onClose: () => void
}

/** 닫으면 옆의 버튼이 곧바로 이 자리로 온다. 두 번 누른 사람의 두 번째 누름이 그 버튼에 닿지 않게 한다. */
function ignoreSecondClick() {
  window.addEventListener('click', (event) => {
    if (event.detail < 2) return
    event.preventDefault()
    event.stopPropagation()
  }, { capture: true, once: true })
}

export function DetailCloseButton({ label, onClose, returnToMyPage = false }: DetailCloseButtonProps) {
  return (
    <button className={[styles.closeButton, returnToMyPage ? styles.myPageButton : ''].filter(Boolean).join(' ')}
      type="button" aria-label={returnToMyPage ? '마이페이지로 돌아가기' : label}
      data-mypage-return={returnToMyPage || undefined} onClick={() => { ignoreSecondClick(); onClose() }}>
      <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
        {returnToMyPage && <path className={styles.myPageArrow} d="M19 12H5.6 M11.4 6.2 L6.1 11.4 Q5.5 12.0 6.1 12.6 L11.4 17.8" />}
        <path className={returnToMyPage ? styles.myPageClose : undefined} d="M6.8 6.8 L17.2 17.2 M17.2 6.8 L6.8 17.2" />
      </svg>
      {returnToMyPage && <span>마이페이지</span>}
    </button>
  )
}

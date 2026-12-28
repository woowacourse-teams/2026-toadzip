import { useEffect, useState } from 'react'
import { getCurrentAdmin } from '../auth/api'
import type { DraftStatus } from './useCorrectionDraft'
import styles from './PdfCorrection.module.css'

/** 임시저장에 실패하면 입력을 지킬 방법을 안내한다. 남은 로그인 시간과 재로그인 창은 관리자 레이아웃이 보여 준다. */
export function SessionNotice({ status, save }: { status: DraftStatus; save: () => Promise<void> }) {
  const [failed, setFailed] = useState(false)
  useEffect(() => {
    if (status.state !== 'pending') return
    const flush = () => { if (document.hidden) void save() }
    document.addEventListener('visibilitychange', flush)
    return () => document.removeEventListener('visibilitychange', flush)
  }, [save, status.state])
  async function check() {
    try {
      await getCurrentAdmin()
      setFailed(false)
      if (status.state === 'pending' || status.state === 'failed') await save()
    } catch { setFailed(true) }
  }
  if (status.state !== 'failed' && !failed) return null
  return <div role="alert" className={styles.warningNote}>
    입력을 유지하려면 이 창을 열어 두세요. <a href="/admin/login" target="_blank" rel="noreferrer">새 창에서 다시 로그인</a> 후{' '}
    <button type="button" className={styles.stTextButton} onClick={() => void check()}>로그인 상태 확인</button>
  </div>
}

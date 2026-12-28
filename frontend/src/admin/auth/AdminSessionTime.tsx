import { useState } from 'react'
import { AdminApiError, getCurrentAdmin } from './api'
import { useAdminSessionRemaining } from './adminSessionActivity'
import styles from './AdminLayout.module.css'

const SOON_SECONDS = 5 * 60

/** 메뉴 아래의 남은 로그인 시간과 연장 버튼. 관리자 API를 부르면 서버가 로그인 시간을 처음부터 다시 센다. */
export function AdminSessionTime({ timeoutSeconds }: { timeoutSeconds: number | undefined }) {
  const { remaining } = useAdminSessionRemaining(timeoutSeconds)
  const [extending, setExtending] = useState(false)
  const [failed, setFailed] = useState(false)
  if (remaining === null) return null

  async function extend() {
    setExtending(true)
    setFailed(false)
    try {
      await getCurrentAdmin()
    } catch (cause) {
      // 로그인이 이미 풀렸으면 재로그인 창이 뜬다.
      setFailed(!(cause instanceof AdminApiError && cause.status === 401))
    } finally {
      setExtending(false)
    }
  }

  const time = `${Math.floor(remaining / 60)}:${String(remaining % 60).padStart(2, '0')}`
  return <div className={styles.session}>
    <div className={styles.sessionRow}>
      <span className={styles.sessionTime} data-soon={remaining <= SOON_SECONDS}>
        <span className={styles.sessionLabel}>남은 로그인 시간</span><time role="timer">{time}</time>
      </span>
      <button type="button" className={styles.extendButton} disabled={extending} onClick={() => void extend()}
        aria-label="로그인 연장" title="로그인 연장">연장</button>
    </div>
    {failed ? <p role="alert" className={styles.sessionError}>연장하지 못했습니다. 다시 눌러 주세요.</p> : null}
  </div>
}

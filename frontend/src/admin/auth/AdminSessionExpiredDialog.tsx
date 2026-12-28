import { useEffect, useRef } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { hasUnsavedChanges } from '../management/useUnsavedChanges'
import { useAdminSessionRemaining } from './adminSessionActivity'
import { getCurrentAdmin } from './api'

// 화면이 세는 시간은 요청이 서버에 닿은 시각보다 조금 이르다. 이만큼 더 기다려야 확인 요청이 로그인을 되살리지 않는다.
const CONFIRM_DELAY_MS = 5_000

/** 로그인이 풀리면 뜨는 재로그인 창. 닫아도 다음 요청이 401이면 다시 뜨고, 다른 탭에서 로그인하면 저절로 닫힌다. */
export function AdminSessionExpiredDialog({ timeoutSeconds }: { timeoutSeconds: number | undefined }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const loginButton = useRef<HTMLButtonElement>(null)
  const navigate = useNavigate()
  const location = useLocation()
  const { remaining, activity } = useAdminSessionRemaining(timeoutSeconds)
  const { expired } = activity
  const timedOut = remaining === 0 && !expired
  // 같은 로그인을 쓰는 사용자 화면이 로그인을 이어 두었을 수 있어, 시간이 다 되면 서버에 한 번 확인한다. 풀렸으면 401이 창을 띄운다.
  useEffect(() => {
    if (!timedOut) return
    const timer = window.setTimeout(() => void getCurrentAdmin().catch(() => {}), CONFIRM_DELAY_MS)
    return () => window.clearTimeout(timer)
  }, [timedOut])
  // activity는 401을 받을 때마다 새 값이라, 닫은 뒤 다시 불러오기를 눌러도 창이 다시 뜬다.
  useEffect(() => {
    if (expired && !dialog.current?.open) {
      dialog.current?.showModal()
      loginButton.current?.focus()
    }
    if (!expired && dialog.current?.open) dialog.current.close()
  }, [expired, activity])

  function login() {
    // 저장하지 않은 입력이 있으면 이 화면을 떠나지 않고 새 창에서 로그인한다.
    if (hasUnsavedChanges()) {
      window.open('/admin/login', '_blank', 'noopener')
      return
    }
    void navigate('/admin/login', { state: { from: `${location.pathname}${location.search}${location.hash}` } })
  }

  return <dialog ref={dialog} className="admin-dialog" aria-labelledby="admin-session-expired-title">
    <h2 id="admin-session-expired-title">로그인이 풀렸습니다</h2>
    <div className="admin-dialog-body">{expired && hasUnsavedChanges()
      ? '새 창에서 로그인하면 작성 중인 내용을 이어서 저장할 수 있습니다.'
      : '다시 로그인하면 보던 화면으로 돌아옵니다.'}</div>
    <div className="admin-dialog-actions">
      <button type="button" onClick={() => dialog.current?.close()}>닫기</button>
      <button ref={loginButton} type="button" className="admin-primary" onClick={login}>다시 로그인</button>
    </div>
  </dialog>
}

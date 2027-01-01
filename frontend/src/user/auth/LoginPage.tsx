import { useEffect, useId, useLayoutEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { releaseBack } from '../../design-system/dialogBack'
import { closeDialog, showDialog } from '../../design-system/exitMotion'
import { setReplaySensitive } from '../../analytics/productAnalytics'
import { PrivacyLinks } from '../../privacy/Privacy'
import { Icon } from '../../design-system/components/Icon'
import { getCurrentUser } from './api'
import { LoginContent } from './LoginContent'
import { LoginBrand } from './LoginBrand'
import { clearLoginReturn, isAdminPath, readLoginReturn, rememberLoginReturn, safeLoginReturn } from './loginReturn'
import styles from './LoginPage.module.css'

/** 모바일 로그인 화면. `over`면 보던 지도를 남겨 둔 채 그 위에 전체 화면 창으로 연다. */
export function LoginPage({ over = false }: { readonly over?: boolean }) {
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const returnTo = safeLoginReturn(params.get('returnTo') ?? readLoginReturn())
  const loginFailed = params.get('login') === 'failed'
  const [sessionError, setSessionError] = useState(false)
  const alertRef = useRef<HTMLDivElement>(null)
  const providerRef = useRef<HTMLAnchorElement>(null)
  const dialogRef = useRef<HTMLDialogElement>(null)
  const titleId = useId()
  const descriptionId = useId()
  useLayoutEffect(() => {
    setReplaySensitive('login_page', true)
    const dialog = dialogRef.current
    const previous = document.activeElement
    showDialog(dialog)
    // 이 화면은 자기 주소가 있어 라우터의 뒤로 가기가 닫는다.
    if (dialog) releaseBack(dialog)
    ;(alertRef.current ?? providerRef.current)?.focus({ preventScroll: true })
    return () => {
      setReplaySensitive('login_page', false)
      if (!dialog) return
      closeDialog(dialog)
      // 지도가 그대로 남아 있어 되살릴 자리가 없다. 로그인하러 떠난 것이면 돌아올 자리를 둔다.
      if (!readLoginReturn(true)) clearLoginReturn()
      if (previous instanceof HTMLElement && previous.isConnected) previous.focus({ preventScroll: true })
    }
  }, [])
  useEffect(() => {
    let active = true
    getCurrentUser().then(user => {
      if (!active || !user) return
      clearLoginReturn()
      void navigate(returnTo, { replace: true })
    }).catch(() => { if (active) setSessionError(true) })
    return () => { active = false }
  }, [navigate, returnTo])
  const cancelUrl = new URL(returnTo, window.location.origin)
  cancelUrl.searchParams.delete('inbox')
  const content = <>
    <header className={styles.header}>
      <Link className={styles.back} aria-label="지도로 돌아가기" to={isAdminPath(cancelUrl.pathname) ? '/explore' : cancelUrl.pathname + cancelUrl.search + cancelUrl.hash} replace
        onClick={(event) => {
          clearLoginReturn()
          if (!over) return
          event.preventDefault()
          void navigate(-1)
        }}>
        <Icon name="left" size={24} />
      </Link>
      <h1 id={titleId}>로그인</h1>
    </header>
    <div className={styles.content}>
      <LoginBrand descriptionId={descriptionId} />
      <LoginContent page loginFailed={loginFailed} sessionError={sessionError} titleId={titleId}
        descriptionId={descriptionId} alertRef={alertRef} providerRef={providerRef}
        onBeginLogin={() => rememberLoginReturn(returnTo, true)} />
    </div>
    <footer className={styles.footer}><PrivacyLinks /></footer>
  </>
  if (!over) return <main className={`${styles.page} ph-no-capture`} aria-labelledby={titleId}>{content}</main>
  return createPortal(<dialog ref={dialogRef} className={`${styles.over} ph-no-capture`} aria-labelledby={titleId}
    onCancel={(event) => { event.preventDefault(); void navigate(-1) }}>
    <div className={styles.page}>{content}</div>
  </dialog>, document.body)
}

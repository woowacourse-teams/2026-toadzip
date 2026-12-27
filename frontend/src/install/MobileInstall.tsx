import { Button } from '../design-system/components/Button'
import { IconButton } from '../design-system/components/IconButton'
import { Icon } from '../design-system/components/Icon'
import { dismissFeedbackPrompt } from '../feedback/feedbackPromptSession'
import { useMobileInstall } from './MobileInstallContext'
import styles from './MobileInstall.module.css'

/** `floating`은 지도 아래 카드 자리에서 다른 카드보다 앞에 띄운다. `hidden`은 지도를 덮은 화면에 잠깐 가려진 동안이고, 그동안에도 의견 요청이 대신 뜨지 않게 문서에 남긴다. */
export function MobileInstallCard({ floating = false, hidden = false }: { readonly floating?: boolean; readonly hidden?: boolean }) {
  const install = useMobileInstall()
  if (!install?.visible || install.dismissed) return null
  return <InstallCard install={install} floating={floating} hidden={hidden} />
}

function InstallCard({ install, floating, hidden }: { readonly install: NonNullable<ReturnType<typeof useMobileInstall>>; readonly floating: boolean; readonly hidden: boolean }) {
  function dismiss() {
    install.dismiss()
    // 안내 하나를 닫자마자 같은 자리에 의견 요청이 뜨지 않게, 이번 방문에서는 묻지 않는다.
    if (floating) dismissFeedbackPrompt()
  }
  return <aside hidden={hidden} data-install-card={floating || undefined} className={`${styles.card} ${floating ? styles.floating : ''}`} aria-label="복덕방 홈 화면 추가">
    <img className={styles.logo} src="/apple-touch-icon.png" width="40" height="40" alt="" />
    <div className={styles.copy}><strong>복덕방을 앱처럼 편하게 열어보세요</strong>
      <Button className={styles.add} disabled={install.busy} onClick={install.open}>{install.busy ? '설치창 여는 중…' : install.platform === 'android' && install.canPrompt ? '복덕방 설치하기' : '앱처럼 사용하기'}</Button>
      {install.message && <span role="status">{install.message}</span>}
    </div>
    <IconButton size="lg" label="홈 화면 추가 안내 닫기" onClick={dismiss}><Icon name="close" /></IconButton>
  </aside>
}

export function MobileInstallAction() {
  const install = useMobileInstall()
  if (!install?.visible) return null
  return <div className={styles.action}>
    <button type="button" disabled={install.busy} onClick={install.open}>{install.platform === 'android' && install.canPrompt ? '복덕방 설치하기' : '홈 화면에 추가'} <span aria-hidden="true">↗</span></button>
    {install.message && <p role="status">{install.message}</p>}
  </div>
}

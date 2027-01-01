import { FeedbackLink } from '../../feedback/FeedbackLink'
import { useEffect, useRef, useState, type ReactNode } from 'react'
import { Link, useLocation, useNavigate } from 'react-router'
import { Button } from '../../design-system/components/Button'
import { IconButton } from '../../design-system/components/IconButton'
import { Icon } from '../../design-system/components/Icon'
import { captureProductEvent } from '../../analytics/productAnalytics'
import { ActionRow } from '../../design-system/components/ActionRow'
import { AnnouncementStatusBadge } from '../../design-system/components/AnnouncementStatusBadge'
import { RequestError } from '../../design-system/components/RequestError'
import { useMobileViewport } from '../../design-system/useMobileViewport'
import { NotificationInterestButton } from '../../notifications/interest/NotificationInterest'
import { useNotificationInterests } from '../../notifications/interest/NotificationInterestContext'
import { EligibleOnlyGuide, EligibleOnlySetting } from '../../notifications/interest/EligibleOnlySetting'
import type { NotificationTarget, NotificationTargetType } from '../../notifications/interest/notificationInterestRepository'
import { MobileInstallAction } from '../../install/MobileInstall'
import { NotificationDeviceList } from '../../notifications/NotificationDeviceList'
import { NotificationPushControl } from '../../notifications/NotificationPushControl'
import { useNotificationPush } from '../../notifications/NotificationPushContext'
import { usePushClientState } from '../../notifications/usePushClientState'
import { pushUiEnabled } from '../../notifications/firebasePushSdk'
import { pushInstallationHelp } from '../../notifications/pushInstallationHelp'
import { NotificationPushHelp } from '../../notifications/NotificationPushHelp'
import { PrivacyLinks } from '../../privacy/Privacy'
import { logoutUser } from '../auth/api'
import { LoginModal } from '../auth/LoginModal'
import { clearLoginReturn, lastExplorerPath, loginPageUrl, readLoginReturn, rememberLoginReturn } from '../auth/loginReturn'
import { keepBehind } from '../../explorer-location/pageBehind'
import { BookmarkButton } from '../bookmarks/BookmarkButton'
import { useBookmarks } from '../bookmarks/BookmarkContext'
import type { BookmarkItem, BookmarkType } from '../bookmarks/bookmarkRepository'
import { useMyPageReturnState } from './mypageNavigation'
import { ConditionManagement } from './ConditionManagement'
import { useConditions } from '../conditions/ConditionsContext'
import { fromProfile, missingFields } from '../conditions/conditionDraft'
import { FIELD_COPY } from '../conditions/conditionFieldCopy'
import { readableAnnouncementTitle } from '../../housing/announcementTitle'
import { applicationNotice } from '../../housing/applicationNotice'
import { shortRegionName } from '../../housing/regionLabel'
import styles from './MyPageView.module.css'

type Kind = NotificationTargetType
type AlarmKind = Kind | 'DEVICES'
type Sub = { readonly section: 'bookmarks'; readonly kind: BookmarkType } | { readonly section: 'notifications'; readonly kind: AlarmKind }
  | { readonly section: 'conditions'; readonly kind: null }

const kindLabels: Record<AlarmKind, string> = { COMPLEX: '단지', ANNOUNCEMENT: '공고', REGION: '지역', DEVICES: '기기 관리' }

// /mypage는 요약 화면이다. 넓은 화면은 고른 관리 화면(기본: 북마크)을 오른쪽에 함께 보여준다.
function readSub(pathname: string, search: string): Sub | null {
  const type = new URLSearchParams(search).get('type')
  if (pathname === '/mypage/bookmarks') return { section: 'bookmarks', kind: type === 'ANNOUNCEMENT' ? 'ANNOUNCEMENT' : 'COMPLEX' }
  if (pathname === '/mypage/notifications') return { section: 'notifications', kind: type === 'ANNOUNCEMENT' || type === 'REGION' || type === 'DEVICES' ? type : 'COMPLEX' }
  if (pathname === '/mypage/conditions') return { section: 'conditions', kind: null }
  return null
}
function subPath(sub: Sub) {
  return { pathname: `/mypage/${sub.section}`, search: sub.kind === 'COMPLEX' || sub.kind === null ? '' : `?type=${sub.kind}` }
}
function subTitle(sub: Sub) {
  return sub.section === 'notifications' ? '알림 관리' : sub.section === 'conditions' ? '내 조건 관리' : '북마크 관리'
}

export function MyPageView({ onOpenComplex, onOpenAnnouncement, onBrowseAnnouncements, onClose }: {
  readonly onOpenComplex: (id: string) => void
  readonly onOpenAnnouncement: (id: string) => void
  readonly onBrowseAnnouncements: () => void
  readonly onClose: () => void
}) {
  const bookmarks = useBookmarks()
  const interests = useNotificationInterests()
  const conditions = useConditions()
  const route = useLocation()
  // 고른 상세가 준비될 때까지 이 화면이 남아 있는 동안에는 떠난 화면을 그대로 보인다.
  const [location, setLocation] = useState(route)
  if (route !== location && route.pathname.startsWith('/mypage')) setLocation(route)
  const navigate = useNavigate()
  const mobile = useMobileViewport()
  const returnState = useMyPageReturnState()
  const selected = readSub(location.pathname, location.search)
  const sub: Sub = selected ?? { section: 'bookmarks', kind: 'COMPLEX' }
  // 넓은 화면은 두 목록을 함께 보여주므로 분류를 목록마다 기억한다.
  const [savedKind, setSavedKind] = useState<BookmarkType>(selected?.section === 'bookmarks' ? selected.kind : 'COMPLEX')
  const [alarmKind, setAlarmKind] = useState<AlarmKind>(selected?.section === 'notifications' ? selected.kind : 'COMPLEX')
  useEffect(() => {
    if (selected?.section === 'bookmarks') setSavedKind(selected.kind)
    if (selected?.section === 'notifications') setAlarmKind(selected.kind)
  }, [selected?.section, selected?.kind])
  function selectKind(next: Sub) {
    if (next.section === 'bookmarks') setSavedKind(next.kind); else if (next.section === 'notifications') setAlarmKind(next.kind)
    void navigate(subPath(next), { replace: true })
  }

  const mode = bookmarks?.mode ?? 'loading'
  const loginResult = new URLSearchParams(location.search).get('login')
  const loginRequested = loginResult === 'required' || loginResult === 'failed'
  const [login, setLogin] = useState(false)
  const loginButton = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    if (mode !== 'member') return
    const returnTo = readLoginReturn(true)
    if (returnTo) { clearLoginReturn(); void navigate(returnTo, { replace: true }); return }
    if (!loginRequested) return
    const params = new URLSearchParams(location.search); params.delete('login')
    void navigate({ pathname: location.pathname, search: params.toString() }, { replace: true })
  }, [mode, loginRequested, location, navigate])
  useEffect(() => {
    if (!mobile || mode !== 'guest' || !(login || loginRequested)) return
    const returnTo = location.pathname + location.search
    rememberLoginReturn(returnTo)
    void navigate(loginPageUrl(returnTo, loginResult === 'failed'), loginRequested ? { replace: true } : { state: keepBehind(location) })
    setLogin(false)
  }, [mobile, mode, login, loginRequested, location, navigate, loginResult])
  function closeLogin() {
    setLogin(false)
    if (!loginRequested) return
    const params = new URLSearchParams(location.search); params.delete('login')
    void navigate({ pathname: location.pathname, search: params.toString() }, { replace: true })
  }

  const [loggingOut, setLoggingOut] = useState(false)
  const [logoutError, setLogoutError] = useState('')
  async function logout() {
    if (loggingOut) return
    setLoggingOut(true); setLogoutError(''); captureProductEvent('logout_requested')
    try {
      await logoutUser()
      captureProductEvent('logout_succeeded')
      window.dispatchEvent(new Event('toadzip:logout')); interests?.resetSession()
      void navigate(lastExplorerPath())
    } catch { captureProductEvent('logout_failed', { failure_reason: 'request_failed' }); setLogoutError('로그아웃하지 못했어요. 다시 시도해 주세요.') }
    finally { setLoggingOut(false) }
  }

  // 마이페이지는 지도를 덮으므로 제목 줄에서 언제든 지도로 돌아갈 수 있게 한다.
  const header = <header className={styles.pageHeader}>
    <h1>마이페이지</h1>
    <IconButton label="지도로 돌아가기" title="지도로 돌아가기" onClick={onClose}>
      <Icon name="close" />
    </IconButton>
  </header>
  if (mode !== 'member') return <div className={`${styles.page} ph-no-capture`} data-view="hub">
    {header}
    <div className={styles.single}>
      {mode === 'loading' && <p className={styles.status} role="status">마이페이지를 불러오는 중…</p>}
      {mode === 'error' && <section><RequestError title="마이페이지를 불러오지 못했어요" onRetry={() => bookmarks?.reload()} /></section>}
      {mode === 'guest' && <section className={styles.guest}>
        <strong>로그인하고 관심 주택을 챙겨 보세요</strong>
        <p>저장한 단지·공고와 새 공고 알림을 한곳에서 관리할 수 있어요.</p>
        <Button ref={loginButton} onClick={() => setLogin(true)}>로그인</Button>
      </section>}
      <PrivacyLinks />
    </div>
    {!mobile && mode === 'guest' && (login || loginRequested) && <LoginModal loginFailed={loginResult === 'failed'} sessionError={false} onClose={closeLogin} returnFocusRef={loginButton} />}
  </div>

  const ready = bookmarks?.listStatus === 'ready'
  const saved = ready ? bookmarks.items : null
  const alarms = interests?.mode === 'member' ? interests.targets : null
  const breakdown = (items: readonly { readonly type: Kind }[], kinds: readonly Kind[]) => kinds.map(kind => `${kindLabels[kind]} ${items.filter(item => item.type === kind).length}`).join(' · ')

  return <div className={`${styles.page} ph-no-capture`} data-view={selected ? 'sub' : 'hub'}>
    <div className={styles.columns}>
      <aside className={styles.hub}>
        {header}
        <section className={styles.account} aria-label="계정">
          <span>{bookmarks?.user?.email ?? '등록된 이메일이 없어요'}</span>
          <button type="button" className={styles.textButton} disabled={loggingOut} onClick={() => void logout()}>로그아웃</button>
        </section>
        {logoutError && <p className={styles.error} role="alert">{logoutError}</p>}
        <UrgentCard onOpenAnnouncement={onOpenAnnouncement} onBrowseAnnouncements={onBrowseAnnouncements} />
        <nav className={styles.menu} aria-label="내 관심 주택">
          {conditions.mode !== 'disabled' && <HubRow to={{ section: 'conditions', kind: null }} current={sub.section === 'conditions'} label="내 조건 관리"
            detail={conditionsSummary(conditions)} />}
          <HubRow to={{ section: 'bookmarks', kind: savedKind }} current={sub.section === 'bookmarks'} label="북마크 관리"
            detail={saved ? breakdown(saved, ['COMPLEX', 'ANNOUNCEMENT']) : '불러오는 중'} />
          <HubRow to={{ section: 'notifications', kind: alarmKind }} current={sub.section === 'notifications'} label="알림 관리"
            detail={alarms ? breakdown(alarms, ['COMPLEX', 'ANNOUNCEMENT', 'REGION']) : '불러오는 중'} />
        </nav>
        <nav className={styles.service} aria-label="서비스">
          <FeedbackLink className={styles.row} state={returnState}><span className={styles.rowLabel}>의견 보내기</span><Chevron /></FeedbackLink>
        </nav>
        <footer className={styles.privacy}><PrivacyLinks /></footer>
      </aside>

      <main className={styles.lists}>
        <section id="mypage-saved" className={styles.sub} aria-labelledby="mypage-saved-title" data-current={sub.section === 'bookmarks' || undefined}>
          <header className={styles.subHeader}>
            <Link className={styles.back} to="/mypage" aria-label="마이페이지로 돌아가기"><Chevron back /></Link>
            <h2 id="mypage-saved-title">{subTitle({ section: 'bookmarks', kind: savedKind })}</h2>
          </header>
          <BookmarkList kind={savedKind} onSelectKind={kind => selectKind({ section: 'bookmarks', kind })} onOpenComplex={onOpenComplex} onOpenAnnouncement={onOpenAnnouncement} />
        </section>
        <section id="mypage-notifications" className={styles.sub} aria-labelledby="mypage-alarm-title" data-current={sub.section === 'notifications' || undefined}>
          <header className={styles.subHeader}>
            <Link className={styles.back} to="/mypage" aria-label="마이페이지로 돌아가기"><Chevron back /></Link>
            <h2 id="mypage-alarm-title">{subTitle({ section: 'notifications', kind: alarmKind })}</h2>
            <PushAction onManage={() => { selectKind({ section: 'notifications', kind: 'DEVICES' }); focusSelectedTab('mypage-notifications', 'DEVICES') }} />
          </header>
          <AlarmList kind={alarmKind} onSelectKind={kind => selectKind({ section: 'notifications', kind })} onOpenComplex={onOpenComplex} onOpenAnnouncement={onOpenAnnouncement} />
        </section>
        {conditions.mode !== 'disabled' && <section id="mypage-conditions" className={styles.sub} aria-labelledby="mypage-conditions-title" data-current={sub.section === 'conditions' || undefined}>
          <header className={styles.subHeader}>
            <Link className={styles.back} to="/mypage" aria-label="마이페이지로 돌아가기"><Chevron back /></Link>
            <h2 id="mypage-conditions-title">내 조건 관리</h2>
          </header>
          <ConditionManagement onBrowseAnnouncements={onBrowseAnnouncements} />
        </section>}
      </main>
    </div>
  </div>
}


function conditionsSummary(conditions: ReturnType<typeof useConditions>): string {
  if (conditions.mode !== 'member') return conditions.mode === 'error' ? '불러오지 못했어요' : '불러오는 중'
  if (!conditions.hasProfile || !conditions.stored) return '입력하면 신청할 수 있는 공고를 찾아 드려요'
  const missing = missingFields(fromProfile(conditions.stored.profile))
  if (missing.length === 0) return '기본 질문에 모두 답했어요'
  return missing.length === 1 ? `${FIELD_COPY[missing[0]].label}만 남았어요` : `${missing.length}개 항목이 비어 있어요`
}

function HubRow({ to, current, label, detail }: {
  readonly to: Sub; readonly current: boolean; readonly label: string; readonly detail: string
}) {
  return <Link className={styles.row} to={subPath(to)} aria-current={current ? 'page' : undefined}>
    <span className={styles.rowLabel}>{label}<small>{detail}</small></span><Chevron />
  </Link>
}

function UrgentCard({ onOpenAnnouncement, onBrowseAnnouncements }: {
  readonly onOpenAnnouncement: (id: string) => void
  readonly onBrowseAnnouncements: () => void
}) {
  const bookmarks = useBookmarks()
  if (bookmarks?.listStatus !== 'ready') return null
  const urgent = bookmarks.items.filter(item => item.type === 'ANNOUNCEMENT' && item.available && isRecruiting(item)).sort(byApplicationUrgency)[0]
  if (!urgent) return <ActionRow description="북마크한 공고 중에 모집하는 공고가 없어요" onClick={onBrowseAnnouncements}>모집 중인 공고 찾아보기</ActionRow>
  const notice = noticeOf(urgent)
  return <ActionRow onClick={() => onOpenAnnouncement(urgent.targetId)}
    description={<>북마크한 공고{notice?.schedule && <> · <span className={styles.schedule} data-urgent={notice.urgent || undefined}>{notice.schedule}</span></>}</>}>
    {readableAnnouncementTitle(urgent.name)}
  </ActionRow>
}

function BookmarkList({ kind, onSelectKind, onOpenComplex, onOpenAnnouncement }: {
  readonly kind: BookmarkType
  readonly onSelectKind: (kind: BookmarkType) => void
  readonly onOpenComplex: (id: string) => void
  readonly onOpenAnnouncement: (id: string) => void
}) {
  const bookmarks = useBookmarks()
  if (!bookmarks || bookmarks.listStatus === 'loading') return <p className={styles.status} role="status">불러오는 중…</p>
  if (bookmarks.listStatus === 'error') return <RequestError title="북마크를 불러오지 못했어요" onRetry={bookmarks.reload} />
  return <KindTabs id="mypage-saved" label="북마크 유형" kinds={['COMPLEX', 'ANNOUNCEMENT']} selected={kind} onSelect={onSelectKind}
    count={value => bookmarks.items.filter(item => item.type === value).length}>
    <BookmarkTargets key={`${bookmarks.user?.id}-${kind}`} kind={kind} onOpenComplex={onOpenComplex} onOpenAnnouncement={onOpenAnnouncement} />
  </KindTabs>
}

function BookmarkTargets({ kind, onOpenComplex, onOpenAnnouncement }: {
  readonly kind: BookmarkType
  readonly onOpenComplex: (id: string) => void
  readonly onOpenAnnouncement: (id: string) => void
}) {
  const bookmarks = useBookmarks()!
  const items = bookmarks.items.filter(item => item.type === kind)
  if (kind === 'ANNOUNCEMENT') items.sort(byApplicationUrgency)
  const [editing, setEditing] = useState(false)
  const [checked, setChecked] = useState<ReadonlySet<string>>(new Set())
  const [confirming, setConfirming] = useState<readonly BookmarkItem[] | null>(null)
  const allCheckbox = useRef<HTMLInputElement>(null)
  const selected = items.filter(item => checked.has(item.targetId))
  const blocked = bookmarks.pending.size > 0
  useEffect(() => {
    if (allCheckbox.current) allCheckbox.current.indeterminate = selected.length > 0 && selected.length < items.length
  }, [selected.length, items.length])
  return <>
    {items.length > 0 && <div className={styles.toolbar}>
      {editing && <label className={styles.selectAll}><input ref={allCheckbox} type="checkbox" checked={selected.length === items.length}
        disabled={blocked || confirming !== null} onChange={event => setChecked(new Set(event.target.checked ? items.map(item => item.targetId) : []))} />전체 선택</label>}
      {selected.length > 0 && <div className={styles.batchActions}>
        <Button variant="secondary" disabled={blocked || confirming !== null} onClick={() => setConfirming(selected)}>북마크 삭제 ({selected.length})</Button>
      </div>}
      <button type="button" className={styles.textButton} aria-pressed={editing} onClick={() => { setEditing(!editing); setChecked(new Set()); setConfirming(null) }}>{editing ? '완료' : '편집'}</button>
    </div>}
    {confirming && <div className={styles.clearAll} role="group" aria-label="북마크 해제 확인">
      <p>{kindLabels[kind]} 북마크 {confirming.length}개를 해제할까요?</p>
      <div><Button variant="secondary" onClick={() => { setConfirming(null); focusSelectedTab('mypage-saved') }}>취소</Button>
        <Button variant="secondary" disabled={blocked} onClick={() => {
          const remaining = confirming.filter(item => items.some(current => current.targetId === item.targetId))
          focusSelectedTab('mypage-saved'); setConfirming(null); setChecked(new Set())
          void Promise.all(remaining.map(item => bookmarks.toggle(item.type, item.targetId)))
        }}>북마크 해제</Button></div>
    </div>}
    {items.length === 0 ? <div className={styles.empty}>
      <strong>저장한 {kind === 'COMPLEX' ? '단지가' : '공고가'} 없어요</strong>
      <p>상세에서 북마크 아이콘을 누르면 여기에 모여요.</p>
    </div> : <ul className={styles.list}>
    {items.map(item => <li key={item.targetId} data-closed={item.status === 'CLOSED' || item.status === 'CANCELLED' || undefined}>
      {editing && <label className={styles.checkbox}><input type="checkbox" aria-label={`${item.name} 선택`} checked={checked.has(item.targetId)}
        disabled={blocked || confirming !== null} onChange={() => setChecked(previous => {
          const next = new Set(previous); if (next.has(item.targetId)) next.delete(item.targetId); else next.add(item.targetId); return next
        })} /></label>}
      <button type="button" className={styles.item} disabled={!item.available}
        onClick={() => kind === 'COMPLEX' ? onOpenComplex(item.targetId) : onOpenAnnouncement(item.targetId)}>
        {kind === 'ANNOUNCEMENT'
          ? <AnnouncementLines name={item.name} item={item} unavailable={!item.available} />
          : <><strong className={styles.name}>{item.name}</strong>
            {(!item.available || item.address) && <span className={styles.meta}>{item.available ? shortRegionName(item.address!) : UNAVAILABLE}</span>}</>}
      </button>
      <div className={styles.actions} onClickCapture={() => focusSelectedTab('mypage-saved')}>
        {item.available && <NotificationInterestButton iconOnly target={{ type: item.type, id: item.targetId, name: item.name, status: item.status, applicationStartDate: item.applicationStartDate, applicationEndDate: item.applicationEndDate }} source="SETTING" />}
        <BookmarkButton iconOnly type={item.type} targetId={item.targetId} name={item.name} />
      </div>
    </li>)}
    </ul>}
  </>
}

function AlarmList({ kind, onSelectKind, onOpenComplex, onOpenAnnouncement }: {
  readonly kind: AlarmKind
  readonly onSelectKind: (kind: AlarmKind) => void
  readonly onOpenComplex: (id: string) => void
  readonly onOpenAnnouncement: (id: string) => void
}) {
  const context = useNotificationInterests()
  const refreshStatus = context?.refreshStatus
  useEffect(() => { if (kind === 'ANNOUNCEMENT') refreshStatus?.() }, [kind, refreshStatus])
  // 지역 줄의 스위치는 내 조건을 알아야 그릴 수 있다. 줄을 먼저 그리면 스위치가 끼어들며 아래 줄이 밀린다.
  const conditionsLoading = useConditions().mode === 'loading'
  return <KindTabs id="mypage-notifications" label="알림 대상 유형" kinds={['COMPLEX', 'ANNOUNCEMENT', 'REGION', 'DEVICES']} selected={kind} onSelect={onSelectKind}
    count={value => value === 'DEVICES' ? undefined : context?.targets.filter(target => target.type === value).length ?? 0}>
    {kind === 'DEVICES'
      ? <section className={styles.devices} aria-label="기기 관리">
        {pushUiEnabled ? <><NotificationPushControl compact /><MobileInstallAction /><NotificationDeviceList expanded /></> : <p>현재 기기 알림을 사용할 수 없어요.</p>}
      </section>
      : !context || context.mode === 'loading' || kind === 'REGION' && conditionsLoading ? <p className={styles.status} role="status">불러오는 중…</p>
        : context.mode === 'error' ? <RequestError title="알림을 불러오지 못했어요" onRetry={context.refreshStatus} />
          : context.mode === 'member' ? <AlarmTargets key={`${context.userId}-${kind}`} kind={kind} onOpenComplex={onOpenComplex} onOpenAnnouncement={onOpenAnnouncement} /> : null}
  </KindTabs>
}

function AlarmTargets({ kind, onOpenComplex, onOpenAnnouncement }: {
  readonly kind: Kind
  readonly onOpenComplex: (id: string) => void
  readonly onOpenAnnouncement: (id: string) => void
}) {
  const context = useNotificationInterests()!
  const targets = context.targets.filter(target => target.type === kind)
  const [editing, setEditing] = useState(false)
  const [checked, setChecked] = useState<ReadonlySet<string>>(new Set())
  const [confirming, setConfirming] = useState<readonly NotificationTarget[] | null>(null)
  const allCheckbox = useRef<HTMLInputElement>(null)
  const selected = targets.filter(target => checked.has(target.id))
  useEffect(() => {
    if (allCheckbox.current) allCheckbox.current.indeterminate = selected.length > 0 && selected.length < targets.length
  }, [selected.length, targets.length])
  function toggle(id: string) {
    setChecked(previous => { const next = new Set(previous); if (next.has(id)) next.delete(id); else next.add(id); return next })
  }
  return <>
    {kind === 'REGION' && targets.length > 0 && <EligibleOnlyGuide />}
    {targets.length > 0 && <div className={styles.toolbar}>
      {editing && <label className={styles.selectAll}><input ref={allCheckbox} type="checkbox" checked={selected.length === targets.length}
        disabled={context.blocked || confirming !== null} onChange={event => setChecked(new Set(event.target.checked ? targets.map(target => target.id) : []))} />전체 선택</label>}
      {selected.length > 0 && <div className={styles.batchActions}>
        <Button variant="secondary" disabled={context.blocked || confirming !== null} onClick={() => setConfirming(selected)}>알림 끄기 ({selected.length})</Button>
      </div>}
      <button type="button" className={styles.textButton} aria-pressed={editing} onClick={() => { setEditing(!editing); setChecked(new Set()); setConfirming(null) }}>{editing ? '완료' : '편집'}</button>
    </div>}
    {confirming && <div className={styles.clearAll} role="group" aria-label="알림 해제 확인">
      <p>{kindLabels[kind]} 알림 {confirming.length}개를 해제할까요?</p>
      <div><Button variant="secondary" onClick={() => { setConfirming(null); focusSelectedTab('mypage-notifications') }}>취소</Button>
        <Button variant="secondary" disabled={context.blocked} onClick={(event) => {
          focusSelectedTab('mypage-notifications'); context.clearAll(event.currentTarget, confirming); setConfirming(null); setChecked(new Set())
        }}>알림 해제</Button></div>
    </div>}
    {targets.length === 0
      ? <div className={styles.empty}><strong>등록한 {kindLabels[kind]} 알림이 없어요.</strong><p>상세나 지역 검색에서 종 아이콘을 누르면 새 공고를 알려드려요.</p></div>
      : <ul className={styles.list}>
        {targets.map(target => <li key={target.id}>
          {editing && <label className={styles.checkbox}><input type="checkbox" aria-label={`${target.name} 선택`} checked={checked.has(target.id)}
            disabled={context.blocked || confirming !== null} onChange={() => toggle(target.id)} /></label>}
          {target.type === 'REGION'
            ? <div className={styles.item}><strong className={styles.name}>{shortRegionName(target.name)}</strong><EligibleOnlySetting target={target} /></div>
            : <button type="button" className={styles.item} onClick={() => target.type === 'COMPLEX' ? onOpenComplex(target.id) : onOpenAnnouncement(target.id)}>
              {target.type === 'ANNOUNCEMENT' ? <AnnouncementLines name={target.name} item={target} />
                : <><strong className={styles.name}>{target.name}</strong><span className={styles.meta}>새 공고가 올라오면 알려 드려요</span></>}
            </button>}
          <div className={styles.actions} onClickCapture={() => focusSelectedTab('mypage-notifications')}><NotificationInterestButton iconOnly target={target} source="SETTING" /></div>
        </li>)}
      </ul>}
    {context.batchError && <p className={styles.error} role="alert">{context.batchError}</p>}
  </>
}

function PushAction({ onManage }: { readonly onManage: () => void }) {
  const push = useNotificationPush()
  const state = usePushClientState(push?.client)
  const [helpOpen, setHelpOpen] = useState(false)
  const [requested, setRequested] = useState(false)
  const needsInstallation = pushInstallationHelp()
  useEffect(() => {
    if (requested && state.status === 'on') setRequested(false)
    if (requested && (state.status === 'error' || state.status === 'off' && state.message)) {
      setRequested(false); onManage()
    }
  }, [requested, state.status, state.message, onManage])
  return <>
    <button type="button" className={styles.pushAction} aria-label={state.status === 'on' ? '알림 켜짐' : '이 기기 알림 켜기'} disabled={pushUiEnabled && !needsInstallation && !push?.error && (state.status === 'loading' || state.status === 'busy')}
      onClick={() => {
        if (state.status === 'on') { onManage(); return }
        if (needsInstallation || 'Notification' in window && Notification.permission === 'denied') { setHelpOpen(true); return }
        if (!pushUiEnabled || !push?.client || push.error || state.status === 'error') { onManage(); return }
        setRequested(true); void push.client.enable()
      }}>{state.status === 'on' ? '알림 켜짐' : '알림 켜기'}</button>
    {helpOpen && <NotificationPushHelp onClose={() => setHelpOpen(false)} />}
  </>
}

// 행이 사라지는 해제 동작 전에 포커스를 현재 분류 탭으로 옮겨 키보드 위치를 잃지 않게 한다.
function focusSelectedTab(id: string, kind?: AlarmKind) {
  const selector = kind ? `#${id}-tab-${kind}` : `#${id}-tabs [role="tab"][aria-selected="true"]`
  document.querySelector<HTMLElement>(selector)?.focus()
}

function KindTabs<K extends AlarmKind>({ id, label, kinds, selected, count, onSelect, children }: {
  readonly id: string
  readonly label: string
  readonly kinds: readonly K[]
  readonly selected: K
  readonly count: (kind: K) => number | undefined
  readonly onSelect: (kind: K) => void
  readonly children: ReactNode
}) {
  const tabs = useRef<Array<HTMLButtonElement | null>>([])
  return <>
    <div id={`${id}-tabs`} className={styles.kinds} role="tablist" aria-label={label}>
      {kinds.map((kind, index) => <button key={kind} ref={(element) => { tabs.current[index] = element }} id={`${id}-tab-${kind}`}
        type="button" role="tab" aria-selected={selected === kind} aria-controls={`${id}-panel`} tabIndex={selected === kind ? 0 : -1}
        data-device={kind === 'DEVICES' || undefined} aria-label={count(kind) === undefined ? kindLabels[kind] : `${kindLabels[kind]} ${count(kind)}`} onClick={() => onSelect(kind)}
        onKeyDown={(event) => {
          const next = event.key === 'ArrowRight' ? (index + 1) % kinds.length
            : event.key === 'ArrowLeft' ? (index + kinds.length - 1) % kinds.length
            : event.key === 'Home' ? 0 : event.key === 'End' ? kinds.length - 1 : null
          if (next === null) return
          event.preventDefault()
          onSelect(kinds[next]!)
          tabs.current[next]?.focus()
        }}>
        {kindLabels[kind]} {count(kind) !== undefined && <span>{count(kind)}</span>}
      </button>)}
    </div>
    <div id={`${id}-panel`} role="tabpanel" aria-labelledby={`${id}-tab-${selected}`}>{children}</div>
  </>
}

function Chevron({ back = false }: { readonly back?: boolean }) {
  return <Icon name={back ? 'left' : 'right'} className={styles.chevron} />
}

type AnnouncementSchedule = Partial<Pick<BookmarkItem, 'status' | 'applicationStartDate' | 'applicationEndDate'>>

const UNAVAILABLE = '지금은 상세 정보를 볼 수 없어요'

function isRecruiting(item: AnnouncementSchedule): item is AnnouncementSchedule & { status: 'APPLYING' | 'BEFORE_APPLICATION' } {
  return item.status === 'APPLYING' || item.status === 'BEFORE_APPLICATION'
}

function noticeOf(item: AnnouncementSchedule) {
  return isRecruiting(item) ? applicationNotice(item.status, (item.status === 'APPLYING' ? item.applicationEndDate : item.applicationStartDate) ?? null) : null
}

/** 공고 목록처럼 상태와 다음 날짜를 먼저, 이름을 그 아래에 보인다. */
function AnnouncementLines({ name, item, unavailable = false }: { readonly name: string; readonly item: AnnouncementSchedule; readonly unavailable?: boolean }) {
  const notice = noticeOf(item)
  const ended = item.status === 'CLOSED' ? '접수 마감' : item.status === 'CANCELLED' ? '공고취소' : null
  return <>
    {(notice || ended) && <span className={styles.statusLine}>
      <AnnouncementStatusBadge label={notice?.label ?? ended!} tone={notice?.tone ?? (item.status === 'CANCELLED' ? 'cancelled' : 'closed')} countdown={notice?.countdown ?? null} />
      {notice?.besideBadge && <span className={styles.schedule} data-urgent={notice.urgent || undefined}>{notice.besideBadge}</span>}
    </span>}
    <strong className={styles.name}>{readableAnnouncementTitle(name)}</strong>
    {unavailable && <span className={styles.meta}>{UNAVAILABLE}</span>}
  </>
}

const urgencyOrder: Record<string, number> = { APPLYING: 0, BEFORE_APPLICATION: 1 }
function byApplicationUrgency(a: BookmarkItem, b: BookmarkItem) {
  const order = (urgencyOrder[a.status ?? ''] ?? 2) - (urgencyOrder[b.status ?? ''] ?? 2)
  if (order !== 0) return order
  const date = (item: BookmarkItem) => (item.status === 'APPLYING' ? item.applicationEndDate : item.applicationStartDate) ?? '9999-12-31'
  return a.status === 'APPLYING' || a.status === 'BEFORE_APPLICATION' ? date(a).localeCompare(date(b)) : date(b).localeCompare(date(a))
}

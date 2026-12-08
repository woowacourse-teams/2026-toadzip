import { useEffect, useMemo, useRef, useState } from 'react'
import { Link, useNavigate, useParams, useSearchParams } from 'react-router'
import { HousingComplexRegistrationPage } from '../registration/HousingComplexRegistrationPage'
import { AnnouncementRegistrationPage } from '../registration/AnnouncementRegistrationPage'
import type { ManagementResource } from './managementContract'
import { ManagementDetail } from './ManagementDetail'
import { ManagementList } from './ManagementList'
import { managementListParams, managementUrl } from './managementNavigation'
import { workReturnTo } from '../shared/workNavigation'
import styles from './ManagementWorkspace.module.css'
import { AdminIcon } from '../shared/AdminIcon'

export function ManagementWorkspace({ resource }: { resource: ManagementResource }) {
  const { id } = useParams()
  const [params] = useSearchParams()
  const navigate = useNavigate()
  const [revision, setRevision] = useState(0)
  const [registrationSession, setRegistrationSession] = useState(0)
  const [showList, setShowList] = useState(false)
  const workspaceRef = useRef<HTMLElement>(null)
  const editorRef = useRef<HTMLElement>(null)
  const addRef = useRef<HTMLAnchorElement>(null)
  const returnFocusRef = useRef<HTMLAnchorElement | 'add' | null>(null)
  const listParams = managementListParams(params, resource)
  const editorSession = useMemo(() => ({ resource, id, registrationSession }), [resource, id, registrationSession])
  const currentEditor = useRef<{ session: typeof editorSession; listParams: URLSearchParams } | null>(null)
  const back = workReturnTo(params) ?? managementUrl(resource, listParams)
  const title = resource === 'complexes' ? '단지' : '공고'

  useEffect(() => {
    if (id) {
      returnFocusRef.current = id === 'new' ? 'add'
        : /^\d+$/.test(id) ? workspaceRef.current?.querySelector<HTMLAnchorElement>(`a[data-management-id="${id}"]`) ?? null : null
      editorRef.current?.focus()
      editorRef.current?.scrollIntoView?.({ block: 'start' })
      return
    }
    // 추가 버튼은 목록에서 상세 머리로 옮겨 다시 그려지므로, 닫을 때 지금 그려진 추가 버튼을 찾는다.
    // 휴지통 보기처럼 돌아갈 버튼이 없으면 작업대로 포커스를 돌려 화면 밖으로 빠지지 않게 한다.
    const target = returnFocusRef.current === 'add' ? addRef.current : returnFocusRef.current
    if (target?.isConnected) target.focus()
    else if (returnFocusRef.current) workspaceRef.current?.focus()
    returnFocusRef.current = null
  }, [id, resource])

  useEffect(() => {
    currentEditor.current = { session: editorSession, listParams: managementListParams(params, resource) }
    return () => { currentEditor.current = null }
  }, [editorSession, params, resource])

  function created(createdId: number) {
    const current = currentEditor.current
    if (!current || current.session.resource !== resource) return
    setRevision(value => value + 1)
    if (current.session === editorSession) {
      navigate(managementUrl(resource, current.listParams, String(createdId)), { replace: true })
    }
  }

  // 목록만 볼 때는 추가 버튼을 새 항목이 들어갈 목록의 건수 줄 오른쪽에 두고, 상세를 열면 제목 줄로 옮긴다.
  const addLink = <Link ref={addRef} className={id ? 'admin-tonal' : 'admin-primary'} to={managementUrl(resource, listParams, 'new')} onClick={() => setRegistrationSession(value => value + 1)}>
    <AdminIcon name="plus" size={16} />
    {title} 추가
  </Link>

  return <section ref={workspaceRef} tabIndex={-1} className={styles.workspace}>
    {/* 상세를 열면 제목·목록 복귀·목록 펼치기·추가를 한 줄에 둔다. 상세 안의 별도 닫기 줄은 같은 일을 해서 두지 않는다. */}
    <header className={styles.heading}>
      <div className={styles.headingTitle}>
        <h1>{title} 관리</h1>
        {id && <Link className={styles.back} to={back}>
          <AdminIcon name="chevronLeft" size={16} />
          목록으로 돌아가기
        </Link>}
      </div>
      <div className="admin-inline">
        {id && <button type="button" aria-expanded={showList} onClick={() => setShowList(current => !current)}>{showList ? '목록과 검색 접기' : '목록과 검색 펼치기'}</button>}
        {id && addLink}
      </div>
    </header>
    <div className={`${styles.body} ${id ? styles.withEditor : ''}`}>
      <div className={styles.listPane} hidden={Boolean(id) && !showList}><ManagementList resource={resource} embedded compact={false} refresh={revision} action={id ? undefined : addLink} /></div>
      {id ? <section ref={editorRef} tabIndex={-1} className={styles.editor} aria-label={`${title} ${id === 'new' ? '추가' : '상세·수정'}`}>
        <div className={styles.editorBody}>{id === 'new' ? resource === 'complexes'
          ? <HousingComplexRegistrationPage key={registrationSession} embedded onCreated={created} />
          : <AnnouncementRegistrationPage key={registrationSession} embedded onCreated={created} />
          : <ManagementDetail key={`${resource}-${id}`} resource={resource} embedded onChanged={() => setRevision(value => value + 1)} />}</div>
      </section> : null}
    </div>
  </section>
}

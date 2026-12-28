import { useEffect, useState } from 'react'
import type { ComplexFloorPlan } from '../../housing/publicHousing'
import { NewWindowMark } from '../shared/AdminIcon'
import { decideFloorPlans, followFloorPlanRule, hideFloorPlans, loadFloorPlanLinks, type FloorPlanLinks, type LinkedHousingType } from './floorPlanLinksApi'
import styles from './FloorPlanLinksEditor.module.css'

/** 주택형을 고르고 맞는 평면도를 눌러 잇거나, 이 단지의 것이 아닌 평면도를 숨긴다. 누를 때마다 저장한다. */
export function FloorPlanLinksEditor({ complexId, readOnly, onSaved, onBusyChange }: {
  readonly complexId: string
  readonly readOnly: boolean
  readonly onSaved: () => void
  readonly onBusyChange: (busy: boolean) => void
}) {
  const [links, setLinks] = useState<FloorPlanLinks | null>(null)
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const [notice, setNotice] = useState('')

  useEffect(() => {
    const controller = new AbortController()
    setError('')
    loadFloorPlanLinks(complexId, controller.signal).then(next => {
      if (controller.signal.aborted) return
      setLinks(next)
      setSelectedId(current => next.housingTypes.some(({ id }) => id === current) ? current : firstToLink(next))
    }).catch(cause => { if (!controller.signal.aborted) setError(messageOf(cause)) })
    return () => controller.abort()
  }, [complexId, attempt])

  async function save(request: () => Promise<FloorPlanLinks>) {
    setBusy(true); onBusyChange(true); setError(''); setNotice('')
    try { const next = await request(); setLinks(next); onSaved(); return next }
    catch (cause) { setError(messageOf(cause)) }
    finally { setBusy(false); onBusyChange(false) }
  }

  const alert = error ? <div className="admin-alert" role="alert"><p>{error}</p>
    <button type="button" disabled={busy} onClick={() => setAttempt(value => value + 1)}>다시 조회</button></div> : null
  if (!links) return alert ?? <p role="status">평면도를 불러오는 중…</p>
  const hiddenUrls = links.hiddenFloorPlans.map(({ imageUrl }) => imageUrl)
  const hide = (imageUrls: readonly string[]) => save(() => hideFloorPlans(complexId, links.version, [...new Set(imageUrls)]))
  // 숨긴 뒤 수집이 돌았으면 저장된 평면도에서도 빠져 있어, 다음 수집이 다시 골라야 보인다. 늦은 공고에 같은 형이 있으면 그 그림이 뽑힌다.
  async function showAgain(imageUrl: string) {
    const next = await hide(hiddenUrls.filter(url => url !== imageUrl))
    if (next && !next.floorPlans.some(plan => plan.imageUrl === imageUrl)) setNotice('다음 평면도 수집 때 보일 그림을 다시 고릅니다.')
  }
  const hidden = links.hiddenFloorPlans.length > 0 ? <section className={styles.hidden} aria-label="숨긴 평면도">
    <h3>숨긴 평면도</h3>
    <ul>{links.hiddenFloorPlans.map(({ typeName, imageUrl }) => <li key={imageUrl}>
      <strong>{typeName}</strong>
      <a href={imageUrl} target="_blank" rel="noreferrer">크게 보기<NewWindowMark /></a>
      {readOnly ? null : <button type="button" aria-label={`${typeName} 평면도 다시 보이기`} disabled={busy}
        onClick={() => void showAgain(imageUrl)}>다시 보이기</button>}
    </li>)}</ul>
  </section> : null
  const status = notice ? <p role="status">{notice}</p> : null
  if (!links.floorPlans.length) return <>{alert}{status}{hidden ?? <p>기관이 올린 평면도가 없습니다.</p>}</>
  const hideButton = ({ typeName, imageUrl }: ComplexFloorPlan) => readOnly ? null
    : <button type="button" aria-label={`${typeName} 평면도 숨기기`} disabled={busy} onClick={() => void hide([...hiddenUrls, imageUrl])}>숨기기</button>
  const selected = links.housingTypes.find(({ id }) => id === selectedId)
  // 이을 주택형이 없어도 사용자에게는 평면도가 보이므로 숨길 수 있어야 한다.
  if (!selected) return <>{alert}{status}<p>등록된 주택형이 없습니다.</p>
    <ul className={styles.grid} aria-label="평면도">{links.floorPlans.map((plan, index) => <li key={`${index}-${plan.typeName}`}>
      <img className={styles.drawing} src={plan.imageUrl} alt={`${plan.typeName} 평면도`} referrerPolicy="no-referrer" loading="lazy" />
      <div className={styles.caption}><strong>{plan.typeName}</strong>
        <p><a href={plan.imageUrl} target="_blank" rel="noreferrer">크게 보기<NewWindowMark /></a>{hideButton(plan)}</p></div>
    </li>)}</ul>{hidden}</>

  const linkedTo = (type: LinkedHousingType) => links.floorPlans.filter(plan => plan.housingTypeIds.includes(type.id))
  const linked = linkedTo(selected)
  const decide = (imageUrls: readonly string[]) => save(() => decideFloorPlans(complexId, selected.id, links.version, [...new Set(imageUrls)]))
  function toggle({ imageUrl }: ComplexFloorPlan, pressed: boolean) {
    const others = linked.map(plan => plan.imageUrl).filter(url => url !== imageUrl)
    void decide(pressed ? others : [...others, imageUrl])
  }

  return <>
    {alert}{status}
    <div className={styles.editor} aria-busy={busy}>
      <ul className={styles.types} aria-label="주택형">{links.housingTypes.map(type => <li key={type.id}>
        <button type="button" data-admin-navigation aria-pressed={type.id === selected.id} disabled={busy} onClick={() => setSelectedId(type.id)}>
          <strong>{type.name}</strong><span>{type.exclusiveArea}㎡</span>
          <small data-missing={(linkedTo(type).length === 0 && !type.decidedByAdmin) || undefined}>{statusOf(type, linkedTo(type))}</small>
        </button></li>)}</ul>
      <section className={styles.plans} aria-label={`${selected.name} 평면도 고르기`}>
        <header><h2>{selected.name} · {selected.exclusiveArea}㎡</h2>
          {!readOnly && selected.decidedByAdmin
            ? <button type="button" disabled={busy} onClick={() => void save(() => followFloorPlanRule(complexId, selected.id, links.version))}>자동 연결로 되돌리기</button> : null}
          {!readOnly && (linked.length > 0 || !selected.decidedByAdmin)
            ? <button type="button" disabled={busy} onClick={() => void decide([])}>맞는 평면도 없음</button> : null}
        </header>
        <ul className={styles.grid}>{links.floorPlans.map((plan, index) => {
          const pressed = plan.housingTypeIds.includes(selected.id)
          const others = links.housingTypes.filter(({ id }) => id !== selected.id && plan.housingTypeIds.includes(id))
          return <li key={`${index}-${plan.typeName}`} data-linked={pressed || undefined}>
            <button type="button" className={styles.plan} aria-pressed={pressed} aria-label={`${plan.typeName} 평면도 ${pressed ? '연결 끊기' : '연결'}`}
              disabled={busy || readOnly} onClick={() => toggle(plan, pressed)}>
              <img src={plan.imageUrl} alt="" referrerPolicy="no-referrer" loading="lazy" />
            </button>
            <div className={styles.caption}>
              <strong>{plan.typeName}{plan.exclusiveArea === null ? '' : ` · ${plan.exclusiveArea}㎡`}</strong>
              {pressed ? <span className="admin-status">연결됨</span> : null}
              {others.length > 0 ? <small>{others.map(({ name }) => name).join(', ')}에 연결됨</small> : null}
              <p>
                <a href={plan.imageUrl} target="_blank" rel="noreferrer">크게 보기<NewWindowMark /></a>
                {plan.perspectiveImageUrl ? <a href={plan.perspectiveImageUrl} target="_blank" rel="noreferrer">투시도<NewWindowMark /></a> : null}
                <a href={plan.source.url} target="_blank" rel="noreferrer" title={plan.source.name}>{plan.source.publishedDate ?? '출처'}<NewWindowMark /></a>
                {hideButton(plan)}
              </p>
            </div>
          </li>
        })}</ul>
        {hidden}
      </section>
    </div>
  </>
}

/** 평면도가 없고 아직 정하지 않은 주택형부터 고른다. */
function firstToLink({ floorPlans, housingTypes }: FloorPlanLinks) {
  const missing = housingTypes.find(({ id, decidedByAdmin }) => !decidedByAdmin && !floorPlans.some(plan => plan.housingTypeIds.includes(id)))
  return (missing ?? housingTypes[0])?.id ?? null
}

function statusOf({ decidedByAdmin }: LinkedHousingType, linked: readonly ComplexFloorPlan[]) {
  if (linked.length === 0) return decidedByAdmin ? '맞는 평면도 없음' : '평면도 미연결'
  return `${linked.map(({ typeName }) => typeName).join(', ')} · ${decidedByAdmin ? '직접 연결' : '자동 연결'}`
}

function messageOf(cause: unknown) {
  return cause instanceof Error ? cause.message : '평면도를 처리하지 못했습니다.'
}

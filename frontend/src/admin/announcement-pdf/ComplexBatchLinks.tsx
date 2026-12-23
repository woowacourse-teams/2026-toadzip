import { useEffect, useRef, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { complexFacts } from '../management/fields'
import type { ComplexCandidate } from '../supply/supplyCorrectionApi'
import { applyComplexLink, loadComplexLink, type ComplexLink } from './complexLookup'
import { complexKey, removedType, resolutionOf, type Review } from './review'
import styles from './PdfCorrection.module.css'

/** 한 번에 불러올 단지 수. 단지마다 상세와 주택타입을 따로 조회한다. */
const parallelLoads = 6
type Choice = { key: string; address: string | null; candidates: ComplexCandidate[]; proposed: number | null }

/** 아직 정하지 않은 단지 가운데 공고문과 도로명주소가 같거나 이름이 같은 후보가 있는 단지. 나머지는 단지마다 따로 정한다. */
function batchChoices(review: Review, keys: string[]): Choice[] {
  const choices = keys.flatMap(key => {
    const resolution = resolutionOf(review, key)
    if (review.complexes[key]?.housingComplexId != null || resolution?.outcome !== 'CHOOSE') return []
    const candidates = resolution.candidates.filter(candidate => candidate.sameName || resolution.address !== null && candidate.roadAddress === resolution.address)
    const kept = review.extraction.sheet.housingTypes.some((type, index) => complexKey(type.complexName) === key && !removedType(review, index))
    return candidates.length && kept ? [{ key, address: resolution.address, candidates }] : []
  })
  // 이름이 같은 단지가 하나뿐이면 미리 골라 둔다. 같은 단지를 두 PDF 단지가 가리키면 어느 쪽인지 몰라 고르지 않는다.
  // 공고문에 주소가 있는데도 주소로 찾지 못했으면 다른 지역의 이름만 같은 단지일 수 있어 고르지 않고, 다른 PDF 단지가 이미 이은 단지도 고르지 않는다.
  const linked = linkedIds(review)
  const sole = ({ address, candidates: [first, ...rest] }: { address: string | null; candidates: ComplexCandidate[] }) => address === null && !rest.length && first.sameName && !linked.has(first.housingComplexId) ? first.housingComplexId : null
  return choices.map(choice => ({ ...choice, proposed: choices.filter(other => sole(other) === sole(choice)).length === 1 ? sole(choice) : null }))
}
/** PDF 단지에 이미 이은 단지 */
const linkedIds = (review: Review) => new Set(Object.values(review.complexes).flatMap(complex => complex.housingComplexId ?? []))
const facts = (candidate: ComplexCandidate) => [candidate.name, candidate.roadAddress, complexFacts(candidate.supplyType, candidate.totalHouseholdCount)].filter(Boolean).join(' · ')

/** 공고문의 단지 이름과 주소. 후보의 주소와 견줘 볼 수 있게 함께 보인다. */
const announced = (choice: Choice) => `${choice.key} · ${choice.address ?? '공고문 주소 없음'}`

/** 후보가 있는 단지를 한 목록에서 주소를 보며 확인하고 함께 잇는다. 고르지 않은 단지는 그대로 남는다. */
export function ComplexBatchLinks({ review, workspace, keys, onChange }: { review: Review; workspace: JsonWorkspace; keys: string[]; onChange: (value: Review) => void }) {
  const [progress, setProgress] = useState<number | null>(null), [error, setError] = useState('')
  const [picked, setPicked] = useState<Record<string, number | null>>({})
  const request = useRef<AbortController | null>(null)
  useEffect(() => () => request.current?.abort(), [review])
  const choices = batchChoices(review, keys)
  if (choices.length < 2) return null
  const busy = progress !== null
  // 공급유형을 바꿔 후보가 달라졌으면 전에 고른 것은 버린다.
  const pickOf = (choice: Choice) => { const chosen = picked[choice.key]; return chosen === undefined || chosen !== null && !choice.candidates.some(item => item.housingComplexId === chosen) ? choice.proposed : chosen }
  const pick = (key: string, id: number | null) => setPicked(current => ({ ...current, [key]: id }))
  const links = choices.flatMap(choice => {
    const candidate = choice.candidates.find(item => item.housingComplexId === pickOf(choice))
    return candidate ? [{ key: choice.key, id: candidate.housingComplexId, name: candidate.name }] : []
  })
  const already = linkedIds(review), duplicate = new Set(links.map(link => link.id)).size !== links.length || links.some(link => already.has(link.id))
  async function connect() {
    const controller = new AbortController()
    request.current = controller
    setProgress(0); setError('')
    try {
      const loaded: { key: string; link: ComplexLink }[] = []
      for (let start = 0; start < links.length; start += parallelLoads) {
        loaded.push(...await Promise.all(links.slice(start, start + parallelLoads).map(async ({ key, id, name }) =>
          ({ key, link: { ...await loadComplexLink(id, controller.signal), id, name, created: false } }))))
        if (controller.signal.aborted) return
        setProgress(loaded.length)
      }
      onChange(loaded.reduce((next, { key, link }) => applyComplexLink(next, workspace, key, link), review))
    } catch {
      if (!controller.signal.aborted) setError('단지 정보를 불러오지 못해 연결하지 않았습니다. 다시 시도하세요.')
      controller.abort()
    } finally {
      setProgress(null)
    }
  }
  return <section className={styles.batchLinks} aria-label="여러 단지 함께 연결">
    <header><strong>{`이름이나 주소가 같은 단지 ${choices.length}곳`}</strong>
      <Button data-design-system disabled={busy || !links.length || duplicate} onClick={() => void connect()}>{busy ? `연결 중… ${progress}/${links.length}` : `선택한 ${links.length}곳 연결`}</Button></header>
    <ul tabIndex={0} aria-label="함께 연결할 단지">{choices.map(choice => <li key={choice.key}>
      {choice.candidates.length === 1
        ? <label><input type="checkbox" disabled={busy} checked={pickOf(choice) !== null} onChange={event => pick(choice.key, event.target.checked ? choice.candidates[0].housingComplexId : null)} />
          <span>{announced(choice)}</span><span>{facts(choice.candidates[0])}</span></label>
        : <label><span /><span>{announced(choice)}</span><select disabled={busy} value={pickOf(choice) ?? ''} onChange={event => pick(choice.key, event.target.value ? Number(event.target.value) : null)}>
          <option value="">{`후보 ${choice.candidates.length}곳 중 선택`}</option>
          {choice.candidates.map(candidate => <option key={candidate.housingComplexId} value={candidate.housingComplexId}>{facts(candidate)}</option>)}</select></label>}
    </li>)}</ul>
    {duplicate && <p role="alert">한 단지를 두 곳에 연결할 수 없습니다. 각각 확인하세요.</p>}
    {error && <p role="alert">{error}</p>}
  </section>
}

import { useEffect, useRef, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import type { JsonWorkspace } from '../announcement-json/api'
import { createHousingComplex } from '../registration/api'
import { lookupAddresses, type AddressCandidate } from './addressLookupApi'
import { namesSeveralComplexes, registrationName } from './complexNames'
import { applyComplexLink } from './complexLookup'
import { complexKey, removedType, resolutionOf, type Review } from './review'
import { savedCoordinate } from './savedCoordinate'
import styles from './PdfCorrection.module.css'

/** 주소 검색은 외부 서비스라 몰아 부르면 거절한다. 한 곳씩 이만큼 쉬며 찾는다. */
const lookupGap = 1000
type Target = { key: string; name: string; address: string; households: number | null; parking: number | null }
/** 주소를 찾아본 결과. place가 있으면 등록할 수 있고, 없으면 reason 때문에 따로 정해야 한다. */
type Found = { place: AddressCandidate; reason?: undefined } | { place: null; reason: string }

/** 아직 정하지 않았고 고를 후보도 없는데 공고문에 주소가 있는 단지. 새로 등록할 단지로 본다. 여러 단지를 묶은 이름으로는 등록하지 않는다. */
function registrationTargets(review: Review, keys: string[]): Target[] {
  return keys.flatMap(key => {
    const resolution = resolutionOf(review, key)
    if (!resolution?.address || resolution.candidates.length || review.complexes[key]?.housingComplexId != null || resolution.outcome === 'LINKED') return []
    if (!review.extraction.sheet.housingTypes.some((type, index) => complexKey(type.complexName) === key && !removedType(review, index))) return []
    const overview = review.extraction.complexes.find(item => item.address === resolution.address)
    const name = registrationName(resolution.agencyComplex?.name ?? resolution.name ?? key)
    return name && ![key || name, name].some(namesSeveralComplexes) ? [{ key, name, address: resolution.address, households: resolution.totalHouseholdCount ?? overview?.totalHouseholdCount ?? null, parking: overview?.parkingCount ?? null }] : []
  })
}
/** 공고문 주소와 같은 곳이 하나이고 좌표가 있으며 등록된 단지가 없을 때만 등록할 곳으로 본다. */
function placeOf(results: AddressCandidate[]): Found {
  const exact = results.filter(item => item.matchesKeyword)
  if (!results.length) return { place: null, reason: '주소 검색 결과 없음' }
  if (exact.length !== 1) return { place: null, reason: exact.length ? '같은 주소가 여러 곳임' : '번지가 같은 주소 없음' }
  if (exact[0].registeredComplexes.length) return { place: null, reason: `같은 주소에 ${exact[0].registeredComplexes[0].name} 있음` }
  if (exact[0].latitude === null || exact[0].longitude === null) return { place: null, reason: '좌표 없음' }
  return { place: exact[0] }
}
const messageOf = (cause: unknown, fallback: string) => cause instanceof Error ? cause.message : fallback

/** 등록된 단지가 없는 단지들을 공고문 주소로 한 번에 등록하고 잇는다. 주소가 분명하지 않은 단지는 남겨 하나씩 정하게 한다. */
export function ComplexBatchRegistration({ review, workspace, keys, rentalType, agencyCode, onChange, onBusy }: { review: Review; workspace: JsonWorkspace; keys: string[]; rentalType: string; agencyCode: string; onChange: (review: Review) => void
  /** 등록하는 동안 단지 정하기의 다른 조작을 막는다. */
  onBusy: (busy: boolean) => void }) {
  const [found, setFound] = useState<Record<string, Found>>({}), [skipped, setSkipped] = useState<Record<string, boolean>>({})
  const [progress, setProgress] = useState<{ label: string; done: number; total: number } | null>(null)
  const latest = useRef({ review, onChange }), request = useRef<AbortController | null>(null)
  latest.current = { review, onChange }
  useEffect(() => () => request.current?.abort(), [])
  const targets = registrationTargets(review, keys), looked = Object.keys(found).length > 0
  if (!rentalType || !targets.length || targets.length < 2 && !looked) return null
  // 같은 필지로 찾은 다른 단지나 이미 정한 단지가 있으면 같은 단지일 수 있다. 그 단지를 먼저 정해 목록에서 빠진 뒤에도 등록하지 않는다.
  const samePlace = (target: Target, current = review) => { const pnu = found[target.key]?.place?.pnu; return pnu !== undefined
    && (Object.entries(found).some(([key, other]) => key !== target.key && other.place?.pnu === pnu) || Object.entries(current.complexes).some(([key, complex]) => key !== target.key && complex.supplyPnu === pnu)) }
  const reasonOf = (target: Target) => samePlace(target) ? '같은 주소의 단지가 또 있음' : found[target.key]?.reason
  const ready = targets.filter(target => found[target.key]?.place && !samePlace(target)), chosen = ready.filter(target => !skipped[target.key])
  const unknown = targets.filter(target => !found[target.key]?.place)

  async function run(label: string, items: Target[], step: (target: Target, signal: AbortSignal) => Promise<void>) {
    const controller = new AbortController()
    request.current = controller
    for (const [done, target] of items.entries()) {
      setProgress({ label, done, total: items.length })
      await step(target, controller.signal)
      if (controller.signal.aborted) return
    }
    setProgress(null)
  }
  const record = (key: string, value: Found) => setFound(current => ({ ...current, [key]: value }))
  const look = () => run('주소 확인 중', unknown, async (target, signal) => {
    try { record(target.key, placeOf(await lookupAddresses(target.address, signal))) }
    catch (cause) { if (!signal.aborted) record(target.key, { place: null, reason: messageOf(cause, '주소를 검색하지 못함') }) }
    await new Promise(done => setTimeout(done, lookupGap))
  })
  const register = async () => { onBusy(true); try { await run('등록 중', chosen, registerOne) } finally { onBusy(false) } }
  async function registerOne(target: Target, signal: AbortSignal) {
    const place = found[target.key].place!
    // 앞 단지를 등록하는 사이 이 단지를 정했거나 삭제했으면 새로 만들지 않는다.
    if (!registrationTargets(latest.current.review, [target.key]).length || samePlace(target, latest.current.review)) return
    try {
      const created = await createHousingComplex({ name: target.name, rentalType, agencyCode,
        address: { roadAddress: place.roadAddress || place.jibunAddress, pnu: place.pnu, legalDongCode: place.legalDongCode, provinceCode: place.provinceCode, cityCountyDistrictCode: place.cityCountyDistrictCode,
          latitude: savedCoordinate(place.latitude!), longitude: savedCoordinate(place.longitude!) },
        totalHouseholdCount: target.households, totalParkingCount: target.parking, completionDate: null,
        heatingType: null, buildingType: null, corridorType: null, hasElevator: null, overviewImageUrl: null, moveOutCountLastYear: null })
      // 등록은 되돌릴 수 없으므로 한 곳을 등록할 때마다 바로 잇는다. 뒤에서 실패해도 등록한 단지가 이어지지 않은 채 남지 않는다.
      // 화면을 떠났으면 그 사이 고친 값을 옛 검토로 덮지 않게 잇지 않는다. 다시 찾으면 등록한 단지가 같은 주소의 단지로 나온다.
      if (signal.aborted) return
      const next = applyComplexLink(latest.current.review, workspace, target.key, { id: created.housingComplexId, name: created.name, created: true, pnu: place.pnu, housingTypes: [] })
      latest.current.onChange(next)
      latest.current = { ...latest.current, review: next }
    } catch (cause) { record(target.key, { place: null, reason: messageOf(cause, '등록하지 못함') }) }
  }
  return <section className={styles.batchLinks} aria-label="새 단지 함께 등록">
    <header><strong>{`등록된 단지가 없는 곳 ${targets.length}곳`}</strong>
      {progress ? <Button data-design-system disabled>{`${progress.label}… ${progress.done}/${progress.total}`}</Button>
        : <div className={styles.actions}>
          {unknown.length > 0 && <Button data-design-system className={ready.length ? styles.secondaryButton : undefined} onClick={() => void look()}>{looked ? `못 찾은 ${unknown.length}곳 다시 찾기` : '공고문 주소로 찾기'}</Button>}
          {ready.length > 0 && <Button data-design-system disabled={!chosen.length} onClick={() => void register()}>{`선택한 ${chosen.length}곳 등록하고 연결`}</Button>}</div>}</header>
    <ul tabIndex={0} aria-label="새로 등록할 단지">{targets.map(target => {
      const place = samePlace(target) ? null : found[target.key]?.place
      return <li key={target.key}><label><input type="checkbox" disabled={!place || progress !== null} checked={Boolean(place) && !skipped[target.key]} onChange={event => setSkipped(current => ({ ...current, [target.key]: !event.target.checked }))} />
        <span>{target.name}</span><span>{place ? place.roadAddress || place.jibunAddress : [target.address, reasonOf(target)].filter(Boolean).join(' · ')}</span></label></li>
    })}</ul>
  </section>
}

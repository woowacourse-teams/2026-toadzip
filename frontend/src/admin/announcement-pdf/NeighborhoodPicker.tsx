import { useEffect, useRef, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import { publicHousingRegionRepository } from '../../housing/publicHousingRegionRepository'
import styles from './PdfCorrection.module.css'

/** auto: 적힌 주소에서 찾은 읍면동이다. 주소를 고치면 다시 찾는다. 운영자가 직접 고른 읍면동은 주소를 고쳐도 둔다. */
export type Neighborhood = { regionCode: string; displayName: string; auto: boolean }
/** 읍면동 법정동 코드(앞 8자리 + 00). 시도·시군구 코드는 고르지 않는다. */
const NEIGHBORHOOD = /^\d{8}00$/
const isNeighborhood = (code: string) => NEIGHBORHOOD.test(code) && !code.endsWith('00000')
type Props = { address: string; selected: Neighborhood | null; onChange: (neighborhood: Neighborhood | null) => void }

/** 주소의 첫 읍·면·동·가까지(예: '전남광주통합특별시 고흥군 도양읍'). 지역 목록의 읍면동 이름과 같은 꼴이다. */
function neighborhoodPrefix(address: string) {
  const words = address.trim().split(/\s+/)
  const end = words.findIndex((word, index) => index > 0 && /^[가-힣0-9]+[읍면동가]$/.test(word))
  return end < 0 ? '' : words.slice(0, end + 1).join(' ')
}

/**
 * 주소 검색에 없고 PNU도 모르는 주소의 행정구역을 정한다. 적힌 주소의 앞부분이 지역 목록의 읍면동 이름과 똑같으면 그 읍면동을 고르고,
 * 못 찾으면(예전 지명 등) 운영자가 읍면동을 찾아 고른다.
 */
export function NeighborhoodPicker({ address, selected, onChange }: Props) {
  const [detecting, setDetecting] = useState(false), [keyword, setKeyword] = useState(''), [results, setResults] = useState<Neighborhood[] | null>(null), [error, setError] = useState('')
  const request = useRef<AbortController | null>(null), detect = useRef<AbortController | null>(null)
  const latest = useRef({ selected, onChange }); latest.current = { selected, onChange }
  useEffect(() => () => { request.current?.abort(); detect.current?.abort() }, [])
  useEffect(() => {
    if (latest.current.selected && !latest.current.selected.auto) return
    detect.current?.abort()
    const prefix = neighborhoodPrefix(address)
    if (!prefix || prefix.length > 50) { setDetecting(false); if (latest.current.selected) latest.current.onChange(null); return }
    const controller = new AbortController(); detect.current = controller
    setDetecting(true)
    const timer = setTimeout(() => {
      publicHousingRegionRepository.search(prefix, controller.signal).then(regions => {
        if (controller.signal.aborted) return
        const found = regions.find(region => isNeighborhood(region.regionCode) && region.displayName === prefix)
        setDetecting(false)
        latest.current.onChange(found ? { regionCode: found.regionCode, displayName: found.displayName, auto: true } : null)
      }, () => { if (!controller.signal.aborted) { setDetecting(false); if (latest.current.selected) latest.current.onChange(null) } })
    }, 300)
    return () => { clearTimeout(timer); controller.abort() }
  }, [address])
  async function search() {
    const query = keyword.trim()
    if (!query) return
    request.current?.abort()
    const controller = new AbortController(); request.current = controller
    setError(''); setResults(null)
    try {
      const regions = await publicHousingRegionRepository.search(query, controller.signal)
      if (!controller.signal.aborted) setResults(regions.filter(region => isNeighborhood(region.regionCode))
        .slice(0, 20).map(region => ({ regionCode: region.regionCode, displayName: region.displayName, auto: false })))
    } catch (cause) {
      if (!controller.signal.aborted) setError(cause instanceof Error ? cause.message : '지역을 검색하지 못했습니다.')
    }
  }
  if (selected) return <div role="status" className={styles.addressStatus}><strong>{`읍면동: ${selected.displayName}`}</strong>
    <span>{selected.auto ? '적은 주소에서 찾았습니다.' : '고른 읍면동으로 등록합니다.'}</span>
    <Button data-design-system className={styles.secondaryButton} onClick={() => onChange(null)}>읍면동 다시 고르기</Button></div>
  if (detecting) return <p role="status" className={styles.hint}>적은 주소에서 읍면동을 찾는 중…</p>
  return <>
    <p className={styles.hint}>적은 주소에서 읍면동을 찾지 못했습니다. 읍면동을 찾아 고르세요.</p>
    <div className={styles.addressSearch}>
      <label>읍면동<input value={keyword} maxLength={50}
        onChange={event => { request.current?.abort(); setKeyword(event.target.value); setResults(null); setError('') }}
        onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); void search() } }} /></label>
      <Button data-design-system className={styles.secondaryButton} disabled={!keyword.trim()} onClick={() => void search()}>읍면동 찾기</Button>
    </div>
    {error && <p role="alert" className={styles.error}>{error}</p>}
    {results && (results.length ? <ul className={styles.addressCandidates} aria-label="읍면동 검색 결과">
      {results.map(item => <li key={item.regionCode}><button type="button" onClick={() => { onChange(item); setResults(null) }}>
        <strong>{item.displayName}</strong></button></li>)}
    </ul> : <p className={styles.hint}>찾는 읍면동이 없습니다. 읍·면·동 이름만 넣어 다시 찾으세요.</p>)}
  </>
}

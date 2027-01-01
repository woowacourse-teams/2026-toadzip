import { useEffect, useRef, useState } from 'react'
import type { JsonWorkspace } from '../announcement-json/api'
import type { ComplexResolutions } from '../supply/supplyCorrectionApi'
import { applyComplexLink, loadComplexLink, lookupComplexes, type ComplexLink } from './complexLookup'
import type { HousingCandidates } from './matching'
import { addHousingType, complexKey, resolutionOf, type AddedHousingType, type Review } from './review'

export function useAddedComplex(review: Review, workspace: JsonWorkspace, key: string, rentalType: string) {
  const [results, setResults] = useState<ComplexResolutions | null>()
  const [registered, setRegistered] = useState<{ id: number; name: string }>()
  const [link, setLink] = useState<ComplexLink>()
  const [error, setError] = useState('')
  const [creating, setCreating] = useState(false)
  const [linking, setLinking] = useState(false)
  const request = useRef<AbortController | null>(null)
  const { extraction } = review
  const id = String(workspace.detail.summary.id)

  useEffect(() => {
    setResults(undefined); setRegistered(undefined); setLink(undefined); setError(''); setLinking(false)
    if (!key) return
    const controller = new AbortController()
    const { signal } = controller
    request.current = controller
    const timer = setTimeout(async () => {
      try {
        const found = await lookupComplexes(id, extraction, rentalType, signal, key)
        if (signal.aborted) return
        setResults(found)
        // 주소로 단지가 정해졌으면 바로 이어 그 단지의 주택타입을 고르게 한다. 다른 단지면 '변경'으로 바꾼다.
        const sure = resolutionOf({ resolutions: found }, key)
        if (sure?.outcome === 'LINKED' && sure.housingComplexId !== null) await choose(sure.housingComplexId, sure.housingComplexName ?? key)
      } catch {
        if (!signal.aborted) setResults(null)
      }
    }, 250)
    return () => { clearTimeout(timer); controller.abort() }
  }, [key, rentalType, extraction, id])

  async function choose(id: number, name: string, created = false) {
    const signal = request.current?.signal
    if (!signal || signal.aborted) return
    if (created) setRegistered({ id, name })
    setLinking(true); setError('')
    try {
      const detail = await loadComplexLink(id, signal)
      if (!signal.aborted) setLink({ ...detail, id, name, created })
    } catch (cause) {
      if (!signal.aborted) setError(cause instanceof Error ? cause.message : '단지를 불러오지 못했습니다.')
    } finally { if (!signal.aborted) setLinking(false) }
  }

  const resolution = resolutionOf({ resolutions: results }, key)
  function add(items: AddedHousingType[], housing: HousingCandidates) {
    // 초안을 다시 열 때도 같은 단지를 기준으로 주택형을 짝짓고 직접 선택을 복원한다.
    let base = review
    if (resolution && results && (link || resolution.outcome !== 'LINKED')) {
      const previous = review.resolutions?.complexes.filter(item => complexKey(item.sheetName) !== key) ?? []
      base = { ...review, resolutions: { complexes: [...previous, resolution], missingFromSheet: results.missingFromSheet } }
    }
    const next = items.reduce((current, item) => addHousingType(current, workspace, housing, item), base)
    return link ? applyComplexLink(next, workspace, key, link) : next
  }
  return { results, resolution, registered, link, error, creating, setCreating, linking, choose, clear: () => { setLink(undefined); setRegistered(undefined) }, add }
}

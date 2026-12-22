import { getManagementDetail } from '../management/api'
import { isRecord } from '../management/managementContract'
import { getMatchingHousingTypes } from '../ingest/supplyMatchingApi'
import { resolveComplexes, type LinkedComplex } from '../supply/supplyCorrectionApi'
import type { Extraction } from './extraction'
import { complexKey, decideComplex, type Review } from './review'

export function lookupComplexes(id: string, extraction: Extraction, rentalType: string, signal?: AbortSignal, adding?: string) {
  const names = new Set(extraction.sheet.housingTypes.map(type => complexKey(type.complexName)))
  if (adding) names.add(adding)
  return resolveComplexes(id, { ...rentalType ? { rentalType } : {},
    overviews: extraction.complexes.map(({ name, address, totalHouseholdCount }) => ({ name, address, totalHouseholdCount })),
    sheetComplexNames: [...names] }, signal)
}

export async function loadComplexLink(id: number, signal: AbortSignal) {
  const [detail, housingTypes] = await Promise.all([getManagementDetail('complexes', String(id), signal), getMatchingHousingTypes(id, signal)])
  const pnu = isRecord(detail.data.address) && typeof detail.data.address.pnu === 'string' ? detail.data.address.pnu : ''
  return { pnu, housingTypes }
}

export type ComplexLink = Awaited<ReturnType<typeof loadComplexLink>> & { id: number; name: string; created: boolean }

/** PDF 단지 이름 하나를 단지 여러 곳에 잇는다. 그 주택형은 어느 단지의 집인지 몰라 주택타입 후보가 없다. */
export function applySeveralComplexes(review: Review, key: string, several: LinkedComplex[]) {
  const current = review.complexes[key]
  return decideComplex(review, key, { ...current, housingComplexId: null, housingComplexName: null, supplyPnu: null, several, chosen: true, auto: false }, [])
}

export function applyComplexLink(review: Review, key: string, link: ComplexLink) {
  const current = review.complexes[key]
  return decideComplex(review, key, { ...current, housingComplexId: link.id, housingComplexName: link.name,
    several: undefined, supplyPnu: link.pnu || null, category: link.created ? 'NEW_SUPPLY' : current.category ?? 'RESUPPLY', chosen: true, auto: false }, link.housingTypes)
}

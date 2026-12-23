import type { JsonWorkspace } from '../announcement-json/api'
import { getManagementDetail } from '../management/api'
import { isRecord } from '../management/managementContract'
import { getMatchingHousingTypes } from '../ingest/supplyMatchingApi'
import { resolveComplexes } from '../supply/supplyCorrectionApi'
import type { Extraction } from './extraction'
import { complexKey, decideComplex, pairLinkedTypes, type Review } from './review'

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

export function applyComplexLink(review: Review, workspace: JsonWorkspace, key: string, link: ComplexLink) {
  const current = review.complexes[key]
  return pairLinkedTypes(decideComplex(review, key, { ...current, housingComplexId: link.id, housingComplexName: link.name,
    supplyPnu: link.pnu || null, category: link.created ? 'NEW_SUPPLY' : current.category ?? 'RESUPPLY', chosen: true, auto: false }, link.housingTypes), key, workspace)
}

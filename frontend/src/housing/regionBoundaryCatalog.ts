import { findCatalogRegion } from './publicHousingRegion'
import type { RegionBoundaryMetadata } from './regionBoundary.ts'
import index from './regionBoundaryIndex.json'
import points from './regionRepresentativePoints.json'

const representativePoints: Readonly<Record<string, { latitude: number; longitude: number }>> = points
import { createRegionBoundaryRepository } from './regionBoundaryRepository.ts'

const metadataByCode = new Map<string, RegionBoundaryMetadata>(
  index.regions.map((metadata) => [metadata.regionCode, {
    ...metadata, representativePoint: representativePoints[metadata.regionCode],
  }]),
)

export function findRegionBoundaryMetadata(regionCode: string): RegionBoundaryMetadata | null {
  return metadataByCode.get(regionCode) ?? null
}

/** 읍·면·동 코드(10자리)가 속한 시·군·구 코드. 읍·면·동이 아니면 null */
export function parentRegionCode(regionCode: string): string | null {
  return regionCode.length === 10 ? regionCode.slice(0, 5) : null
}

// 육지에서 멀어 함께 담으면 지도 대부분이 바다가 되는 옹진군(백령도)과 울릉군(독도)
const FAR_ISLAND_DISTRICTS = new Set(['28720', '47940'])

/** 경계선이 없는 시·도는 먼 섬을 뺀 시·군·구를 모두 담는 범위를, 읍·면·동은 속한 시·군·구의 범위를 돌려준다. */
export function findRegionBounds(regionCode: string): RegionBoundaryMetadata['bounds'] | null {
  const own = metadataByCode.get(regionCode)?.bounds
  if (own) return own
  const parent = parentRegionCode(regionCode)
  if (parent) return metadataByCode.get(parent)?.bounds ?? null
  if (regionCode.length !== 2) return null
  const districts = index.regions
    .filter((region) => region.regionCode.startsWith(regionCode) && !FAR_ISLAND_DISTRICTS.has(region.regionCode))
    .map(({ bounds }) => bounds)
  return enclosingBounds(districts)
}

/** '경상북도 김천시' 같은 지역 이름들을 모두 담는 범위. 아는 이름이 하나도 없으면 null */
export function findBoundsByRegionNames(names: readonly string[]): RegionBoundaryMetadata['bounds'] | null {
  const wanted = new Set(names.map((name) => name.trim()))
  return enclosingBounds(index.regions.filter(({ name }) => wanted.has(name)).map(({ bounds }) => bounds))
}

function enclosingBounds(areas: readonly RegionBoundaryMetadata['bounds'][]): RegionBoundaryMetadata['bounds'] | null {
  if (areas.length === 0) return null
  return {
    southWestLat: Math.min(...areas.map(({ southWestLat }) => southWestLat)),
    southWestLng: Math.min(...areas.map(({ southWestLng }) => southWestLng)),
    northEastLat: Math.max(...areas.map(({ northEastLat }) => northEastLat)),
    northEastLng: Math.max(...areas.map(({ northEastLng }) => northEastLng)),
  }
}

export function findRegionBoundaryName(regionCode: string): string | null {
  return metadataByCode.get(regionCode)?.name
    ?? index.unavailable.find((region) => region.regionCode === regionCode)?.name
    ?? findCatalogRegion(regionCode)?.displayName
    ?? null
}

export const regionBoundaryRepository = createRegionBoundaryRepository({
  version: index.version,
  findMetadata: findRegionBoundaryMetadata,
})

import type { AnnouncementDetail, MapComplex } from '../../housing/publicHousing.ts'
import { rowsByHome } from '../../housing/recruitedHome.ts'

/** 지도에 보일 단지 한 곳. 서버 지도 응답의 단지와 같은 모양이다. */
export type LocatedComplex = Omit<MapComplex, 'raw'>

/** 공고가 모집하는 단지 가운데 위치를 아는 곳을, 이번 모집 금액과 함께 지도에 보일 모양으로 모은다. */
export function recruitingComplexes(detail: AnnouncementDetail): LocatedComplex[] {
  const rows = new Map<string, AnnouncementDetail['supplyRows'][number][]>()
  for (const row of detail.supplyRows.flatMap(rowsByHome)) {
    if (row.complex) rows.set(row.complex.complexId, [...rows.get(row.complex.complexId) ?? [], row])
  }
  return [...rows].flatMap(([complexId, supplied]) => {
    const { name, latitude, longitude } = supplied[0].complex!
    if (latitude == null || longitude == null) return []
    const amounts = supplied.flatMap(({ targets }) => targets)
    const deposits = amounts.map(({ deposit }) => deposit)
    const rents = amounts.map(({ monthlyRent }) => monthlyRent)
    const areas = supplied.map(({ exclusiveArea, housingType }) => exclusiveArea ?? housingType?.exclusiveArea ?? null)
    return [{
      complexId, name, latitude, longitude,
      applicationStatus: detail.applicationStatus,
      rentalType: detail.rentalType,
      agency: detail.agency,
      depositMin: lowest(deposits), depositMax: highest(deposits),
      monthlyRentMin: lowest(rents), monthlyRentMax: highest(rents),
      exclusiveAreaMin: lowest(areas), exclusiveAreaMax: highest(areas),
    }]
  })
}

function lowest(values: readonly (number | null)[]) {
  const known = values.filter((value) => value !== null)
  return known.length ? Math.min(...known) : null
}

function highest(values: readonly (number | null)[]) {
  const known = values.filter((value) => value !== null)
  return known.length ? Math.max(...known) : null
}

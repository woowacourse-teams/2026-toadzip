import { expect, it } from 'vitest'
import type { AnnouncementDetail } from '../../housing/publicHousing.ts'
import { recruitingComplexes } from './recruitingComplexes.ts'

const complex = (complexId: string, latitude: number | null = 37) => ({
  complexId, name: `단지 ${complexId}`, address: null, latitude, longitude: latitude === null ? null : 127, totalHouseholdCount: null, overviewImageUrl: null,
})
const row = (place: ReturnType<typeof complex> | null, exclusiveArea: number, amounts: readonly (readonly [number | null, number | null])[]) => ({
  complex: place, exclusiveArea, housingType: null, targets: amounts.map(([deposit, monthlyRent]) => ({ deposit, monthlyRent })),
})
const announcement = (supplyRows: readonly unknown[]) => ({
  applicationStatus: 'APPLYING', rentalType: 'NATIONAL_RENTAL', agency: null, supplyRows,
}) as unknown as AnnouncementDetail

it('한 단지의 여러 공급 행을 한 곳으로 모아 이번 모집 금액과 면적의 범위를 낸다', () => {
  const [only, ...rest] = recruitingComplexes(announcement([
    row(complex('1'), 26, [[3_000, 20], [2_000, 30]]),
    row(complex('1'), 46, [[null, null], [5_000, 40]]),
  ]))
  expect(rest).toEqual([])
  expect(only).toMatchObject({ complexId: '1', applicationStatus: 'APPLYING', depositMin: 2_000, depositMax: 5_000, monthlyRentMin: 20, monthlyRentMax: 40, exclusiveAreaMin: 26, exclusiveAreaMax: 46 })
})

it('위치를 모르는 단지와 이어지지 않은 공급 행은 뺀다', () => {
  expect(recruitingComplexes(announcement([
    row(complex('1', null), 26, []), row(null, 26, []), row(complex('2'), 26, []),
  ])).map(({ complexId, depositMin }) => [complexId, depositMin])).toEqual([['2', null]])
})

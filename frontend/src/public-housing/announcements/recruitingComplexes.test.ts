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

it('집마다 금액이 다른 공고는 건물마다 그 건물 집들의 금액과 면적을 낸다', () => {
  const home = (complexId: string, unitNumber: string, exclusiveArea: number, deposit: number) => ({
    complexId, buildingDong: null, unitNumber, exclusiveArea, leases: [{ supplyTargetId: '9', target: null, deposit, monthlyRent: 10 }] })
  const purchased = { supplyRowId: '1', complex: null, complexes: [complex('1'), complex('2')], housingType: null,
    targets: [{ supplyTargetId: '9', target: '전체', deposit: null, monthlyRent: null }],
    homes: [home('1', '101', 20, 100), home('2', '201', 40, 300), home('1', '102', 30, 200)] }
  expect(recruitingComplexes(announcement([purchased]))).toMatchObject([
    { complexId: '1', depositMin: 100, depositMax: 200, exclusiveAreaMin: 20, exclusiveAreaMax: 30 },
    { complexId: '2', depositMin: 300, depositMax: 300, exclusiveAreaMin: 40, exclusiveAreaMax: 40 },
  ])
})

it('위치를 모르는 단지와 이어지지 않은 공급 행은 뺀다', () => {
  expect(recruitingComplexes(announcement([
    row(complex('1', null), 26, []), row(null, 26, []), row(complex('2'), 26, []),
  ])).map(({ complexId, depositMin }) => [complexId, depositMin])).toEqual([['2', null]])
})

import { expect, it } from 'vitest'
import type { AddressCandidate, RegisteredComplex } from '../announcement-pdf/addressLookupApi'
import { attachDefaults, buildingRequest, decideBuilding } from './homeBuildings'
import type { HomeListPreview, SupplyRowOption } from './homesApi'

const complex = (housingComplexId: number, rentalType: string): RegisteredComplex => ({ housingComplexId, name: `단지 ${housingComplexId}`, roadAddress: '중앙로 10', rentalType })
const address = (over: Partial<AddressCandidate> = {}): AddressCandidate => ({ roadAddress: '경기도 수원시 팔달구 중앙로 10', jibunAddress: '', pnu: '1'.repeat(19),
  legalDongCode: '4111510100', provinceCode: '41', cityCountyDistrictCode: '41115', latitude: 37.2, longitude: 127.0, matchesKeyword: true, registeredComplexes: [], ...over })

it('같은 주소에 매입임대 단지가 하나면 주소를 검색하지 않고 그 단지로 정한다', () => {
  const decision = decideBuilding('PURCHASED_RENTAL', [complex(1, 'PURCHASED_RENTAL'), complex(2, 'HAPPY_HOUSING')], null)

  expect(decision?.choice).toEqual({ kind: 'existing', complex: complex(1, 'PURCHASED_RENTAL') })
})

it('등록된 단지가 없으면 주소를 검색하고, 같은 주소 하나를 찾으면 새 건물이다', () => {
  expect(decideBuilding('PURCHASED_RENTAL', [], null)).toBeNull()

  expect(decideBuilding('PURCHASED_RENTAL', [], [address(), address({ roadAddress: '중앙로 101', matchesKeyword: false })])?.choice)
    .toEqual({ kind: 'new', address: address() })
})

it.each([
  ['공급유형이 다른 단지가 같은 주소에 있을 때', [complex(2, 'HAPPY_HOUSING')], [address()]],
  ['주소 검색으로 찾은 단지의 공급유형이 다를 때', [], [address({ registeredComplexes: [complex(2, 'HAPPY_HOUSING')] })]],
  ['매입임대 단지가 둘일 때', [complex(1, 'PURCHASED_RENTAL'), complex(3, 'PURCHASED_RENTAL')], [address()]],
  ['같은 주소를 찾지 못했을 때', [], [address({ matchesKeyword: false })]],
  ['찾은 주소에 좌표가 없을 때', [], [address({ latitude: null })]],
])('%s는 관리자가 고른다', (_, registered, addresses) => {
  const decision = decideBuilding('PURCHASED_RENTAL', registered, addresses)

  expect(decision?.choice).toEqual({ kind: 'choose' })
  expect(buildingRequest({ address: '', name: '푸른빌', buildingType: null, hasElevator: null }, decision!.choice)).toBeNull()
})

it('공급표에 붙일 때 이름이 같은 주택형과 공급대상을 먼저 고르고, 금액이 한 벌이면 모든 공급대상의 금액으로 둔다', () => {
  const row = (supplyRowId: number, complexName: string): SupplyRowOption => ({ supplyRowId, complexName, housingTypeName: '1형',
    targets: [{ label: '청년', applicationCondition: '' }, { label: '신혼부부', applicationCondition: '' }] })
  const preview = { groups: ['수원 시', '용인시'], leaseColumns: ['청년', ''], supplyRows: [row(5, '수원시')] } as unknown as HomeListPreview

  expect(attachDefaults(preview)).toEqual({ rows: [5, null], targets: [['청년\n'], ['청년\n', '신혼부부\n']] })
})

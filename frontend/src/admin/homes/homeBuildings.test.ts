import { expect, it } from 'vitest'
import type { AddressCandidate, RegisteredComplex } from '../announcement-pdf/addressLookupApi'
import { buildingRequest, decideBuilding } from './homeBuildings'

const PNU = '1'.repeat(19)
const complex = (housingComplexId: number, rentalType: string): RegisteredComplex => ({ housingComplexId, name: `단지 ${housingComplexId}`, roadAddress: '중앙로 10', rentalType })
const address = (over: Partial<AddressCandidate> = {}): AddressCandidate => ({ roadAddress: '경기도 수원시 팔달구 중앙로 10', jibunAddress: '', pnu: PNU,
  legalDongCode: '4111510100', provinceCode: '41', cityCountyDistrictCode: '41115', latitude: 37.2, longitude: 127.0, matchesKeyword: true, registeredComplexes: [], ...over })
const decide = (registered: RegisteredComplex[], addresses: AddressCandidate[] | null, pnu: string | null = null) =>
  decideBuilding('PURCHASED_RENTAL', { registered, pnu }, addresses)

it('같은 주소에 매입임대 단지가 하나면 주소를 검색하지 않고 그 단지로 정한다', () => {
  expect(decide([complex(1, 'PURCHASED_RENTAL'), complex(2, 'HAPPY_HOUSING')], null)?.choice).toEqual({ kind: 'existing', complex: complex(1, 'PURCHASED_RENTAL') })
})

it('등록된 단지가 없으면 주소를 검색하고, 같은 주소 하나를 찾으면 새 건물이다', () => {
  expect(decide([], null)).toBeNull()
  expect(decide([], [address(), address({ roadAddress: '중앙로 101', matchesKeyword: false })])?.choice).toEqual({ kind: 'new', address: address() })
})

it('같은 주소가 여럿이면 마이홈이 알려 준 필지의 주소로 정하고, 모르면 관리자가 고른다', () => {
  const other = address({ pnu: '2'.repeat(19) })

  expect(decide([], [other, address()], PNU)?.choice).toEqual({ kind: 'new', address: address() })
  expect(decide([], [other, address()])?.choice).toEqual({ kind: 'choose' })
})

it.each([
  ['공급유형이 다른 단지가 같은 주소에 있을 때', [complex(2, 'HAPPY_HOUSING')], [address()], '공급유형이 다른'],
  ['주소 검색으로 찾은 단지의 공급유형이 다를 때', [], [address({ registeredComplexes: [complex(2, 'HAPPY_HOUSING')] })], '공급유형이 다른'],
  ['매입임대 단지가 둘일 때', [complex(1, 'PURCHASED_RENTAL'), complex(3, 'PURCHASED_RENTAL')], [address()], '둘 이상'],
  ['같은 주소를 찾지 못했을 때', [], [address({ matchesKeyword: false })], '똑같은 주소'],
  ['찾은 주소에 좌표가 없을 때', [], [address({ latitude: null })], '위치를 아는 주소'],
])('%s는 까닭을 보이고 관리자가 고른다', (_, registered, addresses, problem) => {
  const decision = decide(registered, addresses)

  expect(decision?.choice).toEqual({ kind: 'choose' })
  expect(decision?.problem).toContain(problem)
  expect(buildingRequest({ address: '', name: '푸른빌', buildingType: null, hasElevator: null, totalHouseholdCount: null }, decision!.choice)).toBeNull()
})

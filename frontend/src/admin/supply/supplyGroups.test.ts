import { expect, it } from 'vitest'
import { emptyGroups, groupSupply, supplyTotals } from './supplyGroups'
import { housingType, sampleSheet } from './fixtures/sheet'
import type { AnnouncementComplex } from './supplyCorrectionApi'

const complex = (id: number, name: string): AnnouncementComplex => ({ id, name, roadAddress: null, housingComplexId: null, housingComplexName: null, linkMethod: null, rowCount: 0 })

it('주택형을 announcementComplexId로 묶고, id 없는 새 행은 단지명으로 묶으며, 어디에도 없으면 단지 미지정에 모은다', () => {
  const sheet = sampleSheet()
  sheet.housingTypes = [housingType({ key: 'row:1', name: '33', announcementComplexId: 1 }), housingType({ key: 'new:a', name: '51', announcementComplexId: null, complexName: ' 금석 ', displayOrder: 1 }),
    housingType({ key: 'row:3', name: '59', announcementComplexId: 99, displayOrder: 2 }), housingType({ key: 'new:b', name: '84', announcementComplexId: null, complexName: '모르는 단지', displayOrder: 3 })]
  const groups = groupSupply(sheet, [complex(1, '혁신 A1'), complex(2, '금석'), complex(3, '빈 단지')], [])
  expect(groups.map(group => [group.complex?.name ?? null, group.types.map(type => type.key)])).toEqual([
    ['혁신 A1', ['row:1']], ['금석', ['new:a']], ['빈 단지', []], [null, ['row:3', 'new:b']]])
  expect(emptyGroups(groups).map(group => group.complex?.name)).toEqual(['빈 단지'])
})

it('원천 줄 수는 공고 단지 이름이나 연결 단지 이름과 같은 줄만 센다', () => {
  const sheet = { ...sampleSheet(), housingTypes: [] }
  const linked = { ...complex(1, '음성금석 국민임대'), housingComplexName: '음성금석아파트' }
  const lines = [{ complexLabel: '음성금석 국민임대', typeName: '33', exclusiveArea: 33, householdCount: 5 }, { complexLabel: '음성금석아파트', typeName: '51', exclusiveArea: 51, householdCount: 5 },
    { complexLabel: '다른 단지', typeName: '51', exclusiveArea: 51, householdCount: 5 }]
  expect(groupSupply(sheet, [linked, complex(2, '다른 단지 아님')], lines).map(group => group.sourceCount)).toEqual([2, 0])
})

it('합계는 원천 세대수와 공급표 당첨 수가 모두 있을 때만 계산한다', () => {
  const line = (householdCount: number | null) => ({ complexLabel: 'a', typeName: 'a', exclusiveArea: null, householdCount })
  expect(supplyTotals(sampleSheet(), [line(10), line(null), line(4)])).toEqual({ source: 14, sheet: 17, unknown: 0 })
  // 모집수를 알 수 없는 주택형은 공급표 합계에 들어가지 않으므로 몇 개가 빠졌는지 함께 돌려준다.
  const withUnknown = { ...sampleSheet(), housingTypes: [...sampleSheet().housingTypes, housingType({ key: 'new:1', name: '84C', displayOrder: 2 })] }
  expect(supplyTotals(withUnknown, [line(10)])).toEqual({ source: 10, sheet: 17, unknown: 1 })
  expect(supplyTotals(sampleSheet(), [line(null)])).toBeNull()
  expect(supplyTotals({ ...sampleSheet(), quotas: [] }, [line(3)])).toBeNull()
})

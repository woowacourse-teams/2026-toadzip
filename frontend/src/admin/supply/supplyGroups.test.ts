import { expect, it } from 'vitest'
import { emptyGroups, groupSupply } from './supplyGroups'
import { housingType, sampleSheet } from './fixtures/sheet'
import type { AnnouncementComplex } from './supplyCorrectionApi'

const complex = (id: number, name: string): AnnouncementComplex => ({ id, name, roadAddress: null, housingComplexId: null, housingComplexName: null, linkMethod: null, rowCount: 0 })

it('주택형을 announcementComplexId로 묶고, id 없는 새 행은 단지명으로 묶으며, 어디에도 없으면 단지 미지정에 모은다', () => {
  const sheet = sampleSheet()
  sheet.housingTypes = [housingType({ key: 'row:1', name: '33', announcementComplexId: 1 }), housingType({ key: 'new:a', name: '51', announcementComplexId: null, complexName: ' 금석 ', displayOrder: 1 }),
    housingType({ key: 'row:3', name: '59', announcementComplexId: 99, displayOrder: 2 }), housingType({ key: 'new:b', name: '84', announcementComplexId: null, complexName: '모르는 단지', displayOrder: 3 })]
  const groups = groupSupply(sheet, [complex(1, '혁신 A1'), complex(2, '금석'), complex(3, '빈 단지')])
  expect(groups.map(group => [group.complex?.name ?? null, group.types.map(type => type.key)])).toEqual([
    ['혁신 A1', ['row:1']], ['금석', ['new:a']], ['빈 단지', []], [null, ['row:3', 'new:b']]])
  expect(emptyGroups(groups).map(group => group.complex?.name)).toEqual(['빈 단지'])
})

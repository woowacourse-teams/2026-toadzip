import type { ComplexFloorPlan } from '../../housing/publicHousing.ts'

export function floorPlan(typeName: string, changes: Partial<ComplexFloorPlan> = {}): ComplexFloorPlan {
  return {
    typeName,
    exclusiveArea: null,
    imageUrl: `https://apply.lh.or.kr/${typeName}.jpg`,
    perspectiveImageUrl: null,
    housingTypeIds: [],
    source: { agency: 'LH', kind: 'ANNOUNCEMENT', name: '행복주택 입주자 모집공고', publishedDate: '2026-11-12', url: 'https://apply.lh.or.kr/notice' },
    ...changes,
  }
}

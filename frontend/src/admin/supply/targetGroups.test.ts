import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { groupsOfLabel, targetGroupLabels, targetGroups } from './targetGroups'

const contract = JSON.parse(readFileSync(resolve(process.cwd(), '../ai-worker/contract/announcement-pdf-extraction/supply-target-groups.json'), 'utf8')) as { groups: string[]; labels: { label: string; groups: string[] }[] }

describe('공급대상 분류 상수', () => {
  it('AI 워커·서버와 함께 쓰는 계약의 상수와 같은 순서이고 모두 화면 이름이 있다', () => {
    expect([...targetGroups]).toEqual(contract.groups)
    expect(Object.keys(targetGroupLabels).sort()).toEqual([...contract.groups].sort())
  })

  it('표기에서 읽는 분류가 계약 예시와 같고, 주거약자용이 아니라는 표기에는 주거약자용을 붙이지 않는다', () => {
    expect(contract.labels.map(({ label }) => [label, groupsOfLabel(label)])).toEqual(contract.labels.map(({ label, groups }) => [label, groups]))
    expect(['고령자(주거약자용 外)', '고령자 (주거약자용 외)', '고령자(주거약자X)'].map(groupsOfLabel)).toEqual([['ELDERLY'], ['ELDERLY'], ['ELDERLY']])
    // 화면 이름을 그대로 적어도 그 분류다.
    expect(targetGroups.map(group => groupsOfLabel(targetGroupLabels[group]))).toEqual(targetGroups.map(group => [group]))
    expect(groupsOfLabel('')).toEqual([])
  })
})

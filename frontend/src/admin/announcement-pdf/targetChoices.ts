import { savedValue, type AddedTarget, type Review } from './review'
import { targetGroupLabels, targetGroups, type TargetGroup } from '../supply/targetGroups'

/** 고른 값: 이 공고 공급대상 순번(문자열), 'group:GENERAL'처럼 그 분류 이름으로 새 대상, 'new'는 직접 적은 이름 */
export const groupPrefix = 'group:'
export const newTarget = 'new'
const compact = (text: string) => text.replace(/\s+/g, '')

/** 이 공고의 공급대상(이름이 같은 대상은 하나만)과 이 공고에 아직 없는 분류. excluded는 이미 고를 수 없는 공급대상 순번이다. */
export function targetChoices(review: Review, excluded: number[] = []) {
  const targets = review.extraction.sheet.targets.map((target, at) => {
    const label = review.labels[at]?.cells.find(cell => cell.field === 'label')
    const name = label ? savedValue(label) : target.label
    return { at, name: typeof name === 'string' && name.trim() ? name.trim() : target.label || `이름 없는 대상 ${at + 1}` }
  }).filter((target, index, all) => all.findIndex(item => item.name === target.name) === index)
  const newGroups = targetGroups.filter(group => !targets.some(target => compact(target.name) === compact(targetGroupLabels[group])))
  const usedNames = new Set(targets.filter(target => excluded.includes(target.at)).map(target => target.name))
  return { targets: targets.filter(target => !usedNames.has(target.name)), newGroups }
}

/** 처음 고를 대상: '일반' 대상이 있으면 그 대상, 없으면 첫 대상, 대상이 없으면 '일반' 분류로 새 대상 */
export function initialTargets(review: Review, excluded: number[] = []) {
  const { targets, newGroups } = targetChoices(review, excluded)
  const general = targets.find(target => compact(target.name) === '일반')
  if (general) return [String(general.at)]
  if (targets.length) return [String(targets[0].at)]
  return newGroups.includes('GENERAL') ? [`${groupPrefix}GENERAL`] : []
}

/** 고른 값을 더할 공급대상으로 바꾼다. 직접 입력을 골랐는데 이름이 비었으면 오류 문장을 돌려준다. */
export function pickedTargets(values: string[], name: string): AddedTarget[] | string {
  if (!values.length) return '공급대상을 하나 이상 고르세요.'
  if (values.includes(newTarget) && !name.trim()) return '새 공급대상 이름을 적으세요.'
  return values.map(value => value === newTarget ? name.trim()
    : value.startsWith(groupPrefix) ? targetGroupLabels[value.slice(groupPrefix.length) as TargetGroup] : Number(value))
}

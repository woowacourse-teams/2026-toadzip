import type { LastSave } from '../../user/conditions/ConditionsContext'

const claimed = new WeakSet<LastSave>()

/**
 * 저장 한 번에 이어지는 동작(목록으로 보내기, 결과로 초점 옮기기)을 한 번만 하게 한다.
 * 마지막 저장은 계속 남아 있어, 표시하지 않으면 뒤로 돌아와 공고를 다시 열 때 또 움직인다.
 */
export function claimSave(save: LastSave): boolean {
  if (claimed.has(save)) return false
  claimed.add(save)
  return true
}

import { useLayoutEffect, useRef, useState, type InputHTMLAttributes } from 'react'
import { withCommas, withoutCommas } from './moneyText'

type Props = Omit<InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange' | 'type' | 'inputMode'> & { value: string; onChange: (value: string) => void }

/**
 * 금액 입력칸. 입력하는 동안에도 세 자리마다 쉼표를 넣어 보이고, 넘기는 값에는 쉼표를 넣지 않는다.
 * 쉼표가 늘거나 줄어도 커서는 고친 숫자 옆에 둔다. 쉼표만 지우면 아무 일도 없어 보이므로 그 옆 숫자를 지운다.
 */
export function MoneyInput({ value, onChange, ...rest }: Props) {
  const input = useRef<HTMLInputElement>(null)
  /** 커서 앞에 있는 글자 수(쉼표 제외) */
  const [caret, setCaret] = useState<{ before: number } | null>(null)
  useLayoutEffect(() => {
    const element = input.current
    if (!caret || !element || document.activeElement !== element) return
    let at = 0
    for (let seen = 0; at < element.value.length && seen < caret.before; at++) if (element.value[at] !== ',') seen++
    element.setSelectionRange(at, at)
  }, [caret])

  function change(element: HTMLInputElement, inputType: string | undefined) {
    const next = withoutCommas(element.value)
    const before = withoutCommas(element.value.slice(0, element.selectionStart ?? element.value.length)).length
    const commaOnly = next === value && element.value.length < withCommas(value).length
    if (commaOnly && inputType === 'deleteContentBackward' && before > 0) {
      setCaret({ before: before - 1 })
      onChange(next.slice(0, before - 1) + next.slice(before))
    } else if (commaOnly && inputType === 'deleteContentForward') {
      setCaret({ before })
      onChange(next.slice(0, before) + next.slice(before + 1))
    } else {
      setCaret({ before })
      onChange(next)
    }
  }
  return <input {...rest} ref={input} inputMode="numeric" value={withCommas(value)}
    onChange={event => change(event.currentTarget, (event.nativeEvent as InputEvent).inputType)} />
}

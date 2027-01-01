import { useRef, type KeyboardEvent } from 'react'

/** Reuses the live result list as suggestions, without making a second API request. */
export function useSearchSuggestionsKeyboard(onClear: () => void) {
  const inputRef = useRef<HTMLInputElement>(null)
  const suggestionsRef = useRef<HTMLDivElement>(null)

  function onKeyDown(event: KeyboardEvent<HTMLElement>) {
    if (event.nativeEvent.isComposing || event.keyCode === 229) return
    const input = inputRef.current
    // 새 결과를 기다리는 동안 남아 있는 것은 앞 검색어의 결과다. Enter로 그것을 고르지 않게 한다.
    const stale = suggestionsRef.current?.matches('[aria-busy="true"], [data-outdated]')
    const buttons = stale ? [] : Array.from(suggestionsRef.current?.querySelectorAll<HTMLButtonElement>(
      'button[data-search-suggestion]:not(:disabled)',
    ) ?? [])
    const current = buttons.indexOf(event.target as HTMLButtonElement)
    const fromInput = event.target === input
    if (!fromInput && current < 0) return

    // 검색어를 다 지워도 앞 결과가 남아 있으면 그것을 닫는다.
    if (event.key === 'Escape' && input && (input.value || suggestionsRef.current)) {
      event.preventDefault()
      event.stopPropagation()
      onClear()
      input.focus({ preventScroll: true })
      return
    }
    if (buttons.length === 0) return
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      const next = fromInput
        ? (event.key === 'ArrowDown' ? 0 : buttons.length - 1)
        : current + (event.key === 'ArrowDown' ? 1 : -1)
      if (next < 0 || next >= buttons.length) input?.focus({ preventScroll: true })
      else buttons[next].focus()
    } else if (event.key === 'Enter' && fromInput) {
      event.preventDefault()
      buttons[0].click()
    }
  }

  return { inputRef, suggestionsRef, onKeyDown }
}

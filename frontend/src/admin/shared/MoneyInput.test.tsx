import { fireEvent, render, screen } from '@testing-library/react'
import { useState } from 'react'
import { expect, it, vi } from 'vitest'
import { MoneyInput } from './MoneyInput'

function open(initial: string) {
  const saved = vi.fn()
  function Host() {
    const [value, setValue] = useState(initial)
    return <MoneyInput aria-label="보증금" value={value} onChange={next => { saved(next); setValue(next) }} />
  }
  render(<Host />)
  const input = screen.getByRole<HTMLInputElement>('textbox', { name: '보증금' })
  input.focus()
  /** 브라우저가 글자를 바꾸고 커서를 옮긴 뒤 input 이벤트를 보내는 순서를 따른다. */
  const edit = (text: string, caret: number, inputType: string) => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, text)
    input.setSelectionRange(caret, caret)
    fireEvent(input, new InputEvent('input', { bubbles: true, inputType }))
  }
  return { input, saved, edit }
}

it('고치는 동안에도 쉼표를 보이고 저장하는 값은 숫자만 넘긴다', () => {
  const { input, saved, edit } = open('59200000')
  expect(input).toHaveValue('59,200,000')
  edit('59,200,0001', 11, 'insertText')
  expect(input).toHaveValue('592,000,001')
  expect(saved).toHaveBeenLastCalledWith('592000001')
})

it('중간 숫자를 고쳐도 커서는 고친 숫자 옆에 남는다', () => {
  const { input, edit } = open('59200000')
  edit('593,200,000', 3, 'insertText')
  expect([input.value, input.selectionStart]).toEqual(['593,200,000', 3])
  edit('5943,200,000', 3, 'insertText')
  expect([input.value, input.selectionStart]).toEqual(['5,943,200,000', 4])
})

it('쉼표 바로 뒤에서 지우면 앞 숫자를, 바로 앞에서 Delete를 누르면 뒤 숫자를 지운다', () => {
  const { input, edit } = open('59200000')
  edit('59200,000', 2, 'deleteContentBackward')
  expect([input.value, input.selectionStart]).toEqual(['5,200,000', 1])
  edit('5200,000', 1, 'deleteContentForward')
  expect([input.value, input.selectionStart]).toEqual(['500,000', 1])
})

it('쉼표와 공백이 든 금액을 붙여 넣어도 숫자만 넘기고, 18자리 금액의 끝자리를 바꾸지 않는다', () => {
  const { input, saved, edit } = open('')
  edit(' 59,300,000 ', 12, 'insertFromPaste')
  expect(saved).toHaveBeenLastCalledWith('59300000')
  edit('999999999999999999', 18, 'insertFromPaste')
  expect(input).toHaveValue('999,999,999,999,999,999')
  expect(saved).toHaveBeenLastCalledWith('999999999999999999')
})

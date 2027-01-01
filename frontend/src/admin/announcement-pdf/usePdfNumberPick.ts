import { useEffect, useRef, type RefObject } from 'react'
import { amountUnit, numberAt, type PdfNumber, type PdfWord } from './pdfNumbers'

/** 공고문에서 누른 수를 받는 입력칸 표시. 받는 칸은 pdfNumberEvent로 수를 받는다. */
export const takesPdfNumber = 'data-takes-pdf-number'
export const pdfNumberEvent = 'pdfnumber'
/** 공고문에서 복사한 글과 함께 싣는 보증금 단위. 숫자만 복사한 글로는 천원 표와 만원 표를 구별하지 못한다. */
export const copiedUnitType = 'application/x-toadzip-amount-unit'
const highlightName = 'pdf-number'

/** 글자 층에서 y 가까이에 있는 글 조각. 한 조각에 수가 여럿이면 수마다 나눈다. */
function wordsNear(layer: Element, y: number) {
  const words: (PdfWord & { range: Range })[] = [], walker = document.createTreeWalker(layer, NodeFilter.SHOW_TEXT)
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const box = node.parentElement!.getBoundingClientRect()
    if (Math.abs((box.top + box.bottom) / 2 - y) > box.height * 3) continue
    for (const match of (node.textContent ?? '').matchAll(/[^\s\d]*\d[\d,.]*|[^\s\d]+/g)) {
      const range = document.createRange()
      range.setStart(node, match.index); range.setEnd(node, match.index + match[0].length)
      const { left, right, top, bottom } = range.getBoundingClientRect()
      words.push({ text: match[0], left, right, top, bottom, range })
    }
  }
  return words
}

/** 복사한 글의 보증금 단위. 고른 자리의 금액을 누를 때와 똑같이 읽고, 금액을 고르지 않았으면 그 쪽에 적힌 단위다. */
function copiedUnit(layer: Element, selected: Range) {
  const { left, right, top, bottom } = selected.getBoundingClientRect(), y = (top + bottom) / 2, page = amountUnit(layer.textContent ?? '')
  const found = numberAt(wordsNear(layer, y), (left + right) / 2, y, page)
  return found?.value ? found.amount && found.amount / found.value : page
}

/** 칸이 검토 영역에 보이는지. 스크롤해 지나갔거나 좁은 화면에서 공고문에 가려진 칸에 넣으면 무엇이 바뀌었는지 모른다. */
function isShown(input: HTMLInputElement) {
  const box = input.getBoundingClientRect(), pane = input.closest('[data-pane]')?.getBoundingClientRect(), center = (box.top + box.bottom) / 2
  return box.height > 0 && (!pane || center >= pane.top && center <= pane.bottom)
}

/**
 * 숫자 칸을 고른 채 공고문의 수를 누르면 그 수를 칸에 알린다. 글을 끌어 고르는 동작은 그대로 두고, 복사하면 금액 단위를 함께 싣는다.
 * returnFocus는 근거로 화면을 옮기지 않고 칸에 초점만 돌려준다.
 */
export function usePdfNumberPick(root: RefObject<HTMLElement | null>, returnFocus: (input: HTMLInputElement) => void) {
  const back = useRef(returnFocus)
  useEffect(() => { back.current = returnFocus })
  useEffect(() => {
    const area = root.current
    if (!area) return
    let input: HTMLInputElement | null = null
    const highlights = typeof CSS !== 'undefined' && 'highlights' in CSS ? CSS.highlights : null
    const mark = (ranges: Range[], layer?: Element) => {
      if (ranges.length) highlights?.set(highlightName, new Highlight(...ranges)); else highlights?.delete(highlightName)
      area.querySelectorAll('[data-pdf-number]').forEach(item => { if (item !== layer) item.removeAttribute('data-pdf-number') })
      if (ranges.length) layer?.setAttribute('data-pdf-number', '')
    }
    const read = (event: MouseEvent): { layer: Element; number: PdfNumber; ranges: Range[] } | null => {
      const layer = input?.isConnected && !input.disabled && isShown(input) && event.target instanceof Element ? event.target.closest('.textLayer') : null
      if (!layer || event.target === layer) return null
      const words = wordsNear(layer, event.clientY), found = numberAt(words, event.clientX, event.clientY, amountUnit(layer.textContent ?? ''))
      if (!found) return null
      const { word, ...number } = found
      return { layer, number, ranges: words.filter(item => item.left >= word.left && item.right <= word.right && item.top >= word.top && item.bottom <= word.bottom).map(item => item.range) }
    }
    const focus = (event: FocusEvent) => {
      const target = event.target
      if (!(target instanceof HTMLElement)) return
      // 공고문을 스크롤하거나 누르는 동안에는 고르던 칸을 기억하고, 그 칸을 표시해 둔다.
      if (target.closest('[data-pane=pdf]')) { input?.setAttribute('data-picking', ''); return }
      input?.removeAttribute('data-picking')
      input = target instanceof HTMLInputElement && target.hasAttribute(takesPdfNumber) ? target : null
      mark([])
    }
    const move = (event: MouseEvent) => {
      const found = event.buttons ? null : read(event)
      mark(found?.ranges ?? [], found?.layer)
    }
    const click = (event: MouseEvent) => {
      if (event.button !== 0 || !getSelection()?.isCollapsed) return
      const found = read(event), receiver = input
      if (!found || !receiver) return
      back.current(receiver)
      receiver.dispatchEvent(new CustomEvent<PdfNumber>(pdfNumberEvent, { bubbles: true, detail: found.number }))
    }
    const copy = (event: ClipboardEvent) => {
      const selection = getSelection(), { anchorNode, focusNode } = selection ?? {}, layerOf = (node?: Node | null) => node?.parentElement?.closest('[data-pane=pdf] .textLayer')
      const layer = layerOf(anchorNode), unit = selection && layer && layer === layerOf(focusNode) ? copiedUnit(layer, selection.getRangeAt(0)) : null
      if (unit !== null) event.clipboardData?.setData(copiedUnitType, String(unit))
    }
    area.addEventListener('focusin', focus); area.addEventListener('mousemove', move); area.addEventListener('click', click)
    // PDF 뷰어가 글자 층에서 복사를 처리하고 이벤트를 멈추므로 그보다 먼저 받는다.
    area.addEventListener('copy', copy, true)
    return () => {
      area.removeEventListener('focusin', focus); area.removeEventListener('mousemove', move); area.removeEventListener('click', click)
      area.removeEventListener('copy', copy, true)
      mark([])
    }
  }, [root])
}

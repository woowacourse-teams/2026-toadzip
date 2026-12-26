import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { expect, it, vi } from 'vitest'
import { BookmarkContext, bookmarkKey, type BookmarkContextValue } from '../../user/bookmarks/BookmarkContext'
import { SaveSuggestion } from './SaveSuggestion'

function bookmarks(saved: boolean): BookmarkContextValue {
  return { mode: 'member', listStatus: 'ready', user: null, items: [], pending: new Set(), error: '', reload: vi.fn(), toggle: vi.fn(),
    optimistic: new Map([[bookmarkKey('ANNOUNCEMENT', '201'), saved]]) } as unknown as BookmarkContextValue
}
const view = (value: BookmarkContextValue | null) => <MemoryRouter><BookmarkContext value={value}>
  <SaveSuggestion announcementId="201" name="성남 행복주택" />
</BookmarkContext></MemoryRouter>

it('저장하면 어디서 다시 보는지 알려 준다', () => {
  const before = bookmarks(false)
  const { rerender } = render(view(before))
  expect(screen.getByRole('status')).toHaveTextContent('나중에 다시 볼 수 있게 저장할까요?')
  fireEvent.click(screen.getByRole('button', { name: '성남 행복주택 북마크 저장' }))
  expect(before.toggle).toHaveBeenCalledExactlyOnceWith('ANNOUNCEMENT', '201')
  rerender(view(bookmarks(true)))
  expect(screen.getByRole('status')).toHaveTextContent('저장했어요. 마이페이지에서 다시 볼 수 있어요.')
})

it('이미 저장한 공고이거나 저장을 쓸 수 없으면 권하지 않는다', () => {
  const { container, rerender } = render(view(bookmarks(true)))
  expect(container).toBeEmptyDOMElement()
  rerender(view(null))
  expect(container).toBeEmptyDOMElement()
})

it('닫으면 다시 권하지 않는다', () => {
  const { container, rerender } = render(view(bookmarks(false)))
  fireEvent.click(screen.getByRole('button', { name: '저장 안내 닫기' }))
  rerender(view(bookmarks(false)))
  expect(container).toBeEmptyDOMElement()
})

import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { createRef } from 'react'
import { MemoryRouter } from 'react-router'
import { expect, it, vi } from 'vitest'
import { BookmarkButton } from '../../user/bookmarks/BookmarkButton'
import { BookmarkProvider } from '../../user/bookmarks/BookmarkProvider'
import { DetailPanelHeader } from './DetailPanelHeader'

it('북마크 저장에 실패하면 제목과 단추 자리를 나눠 쓰지 않고 머리 밖에서 한 번 알리고, 다시 저장하면 지운다', async () => {
  const repository = { list: vi.fn().mockResolvedValue([]), save: vi.fn().mockRejectedValueOnce(new Error('offline')).mockResolvedValue(undefined), remove: vi.fn() }
  render(<MemoryRouter><BookmarkProvider repository={repository} loadUser={async () => ({ id: 7, email: null })}>
    <DetailPanelHeader agencyCode={null} context="" badges={null} titleId="title" title="서울 주택" headingRef={createRef()}
      actions={<BookmarkButton type="COMPLEX" targetId="1" name="서울 주택" iconOnly size="md" />} />
  </BookmarkProvider></MemoryRouter>)
  const button = screen.getByRole('button', { name: '서울 주택 북마크 저장' })
  await waitFor(() => expect(button).toBeEnabled())
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()

  fireEvent.click(button)
  const alert = await screen.findByRole('alert')
  expect(alert).toHaveTextContent('북마크를 변경하지 못했어요. 다시 시도해 주세요.')
  expect(button.closest('header')).not.toContainElement(alert)

  fireEvent.click(button)
  await waitFor(() => expect(repository.save).toHaveBeenCalledTimes(2))
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

import { useState } from 'react'
import { Icon } from '../../design-system/components/Icon'
import { BookmarkButton } from '../../user/bookmarks/BookmarkButton'
import { bookmarkKey, useBookmarks } from '../../user/bookmarks/BookmarkContext'
import styles from './SaveSuggestion.module.css'

/** 공고문까지 본 사람에게 저장을 한 번 권한다. 이미 저장한 공고면 권하지 않는다. */
export function SaveSuggestion({ announcementId, name }: { readonly announcementId: string; readonly name: string }) {
  const bookmarks = useBookmarks()
  const saved = bookmarks !== null && (bookmarks.optimistic.get(bookmarkKey('ANNOUNCEMENT', announcementId))
    ?? bookmarks.items.some((item) => item.type === 'ANNOUNCEMENT' && item.targetId === announcementId))
  const [savedBefore] = useState(saved)
  const [dismissed, setDismissed] = useState(false)
  if (bookmarks === null || savedBefore || dismissed) return null
  return (
    <aside className={styles.suggestion} aria-label="공고 저장 안내">
      <p role="status">{saved ? '저장했어요. 마이페이지에서 다시 볼 수 있어요.' : '나중에 다시 볼 수 있게 저장할까요?'}</p>
      {!saved && <BookmarkButton type="ANNOUNCEMENT" targetId={announcementId} name={name} />}
      <button type="button" className={styles.close} aria-label="저장 안내 닫기" onClick={() => setDismissed(true)}>
        <Icon name="close" size={20} />
      </button>
    </aside>
  )
}

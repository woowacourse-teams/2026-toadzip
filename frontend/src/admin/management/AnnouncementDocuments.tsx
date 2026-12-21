import { useState } from 'react'
import styles from './AnnouncementDocuments.module.css'
import { hasAttachmentUrl } from '../../housing/announcementAttachments'
import { AttachmentDialog } from '../../public-housing/documents/AnnouncementAttachments'
import { SourceUrl } from '../shared/SourceUrl'
import type { ManagementDetailData } from './managementContract'
const attachmentLabels: Record<string, string> = { ANNOUNCEMENT: '공고문', CORRECTION: '정정공고문', CANCELLATION: '취소공고문', REFERENCE: '참고자료', ETC: '기타 첨부파일' }

export function AnnouncementDocuments({ id, detail }: { id: string; detail: ManagementDetailData }) {
  const [selected, setSelected] = useState<string | null>(null)
  const attachments = (detail.attachments ?? []).map(item => ({ attachmentId: String(item.attachmentId),
    fileName: item.fileName, fileTypeLabel: attachmentLabels[item.fileType] ?? item.fileType, fileUrl: item.fileUrl }))
  return <section className={styles.documents}>
    <div className={styles.source}><h2>공식 원문</h2><SourceUrl url={detail.data.originalUrl} /></div>
    {attachments.length > 0 && !detail.summary.deleted
      ? <><h2>첨부파일 {attachments.length}개</h2>
        <ul>{attachments.map(item => <li key={item.attachmentId}>
          <span>{item.fileTypeLabel}</span>
          {hasAttachmentUrl(item)
            ? <button type="button" onClick={() => setSelected(item.attachmentId)}>{item.fileName || item.fileTypeLabel}</button>
            : <span>{item.fileName || item.fileTypeLabel} · 공식 원문에서 확인</span>}
        </li>)}</ul>
      </>
      : <p>{detail.summary.deleted ? '휴지통의 공고는 공식 원문 링크에서 확인할 수 있습니다.' : '등록된 첨부파일이 없습니다. 공식 원문에서 확인하세요.'}</p>}
    {selected !== null && <AttachmentDialog announcementId={id} attachments={attachments}
      initialAttachmentId={selected} initialSelectionMethod="manual" onClose={() => setSelected(null)} />}
  </section>
}

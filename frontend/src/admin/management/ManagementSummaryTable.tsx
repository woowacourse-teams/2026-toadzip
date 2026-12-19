import { applicationStatuses, attentionReasons, processingStages } from './listFilterLabels'
import { Link, useMatch } from 'react-router'
import type { ManagementResource, ManagementSummary } from './managementContract'
import { labels } from './fields'
import { ManagementStatus, PublicationType } from './ManagementStatus'
import styles from './ManagementList.module.css'
import { ComplexVerificationBadge } from './ComplexVerificationBadge'

type Column = { key: string; label: string; /** 비우면 남는 폭을 쓴다. */ width?: number; read: (summary: ManagementSummary) => string | number | boolean | null | undefined; kind?: 'number' | 'status' | 'verification' | 'publication' | 'stage' }
export function ManagementSummaryTable({ items, resource, returnTo, fixedHeight = false, compact = false, inlineSearch, onEdit, editDisabled = false, selection, trash = false }: { items: ManagementSummary[]; resource: ManagementResource; returnTo?: string; fixedHeight?: boolean; compact?: boolean; inlineSearch?: string; onEdit?: (item: ManagementSummary) => void; editDisabled?: boolean
  selection?: { ids: ReadonlySet<number>; disabled?: boolean; onChange: (ids: Set<number>) => void }; trash?: boolean }) {
  const selected = useMatch(`/admin/${resource}/:id`)?.params.id
  if (!items.length) return <div className={`admin-empty ${fixedHeight ? styles.fixedHeight : ''}`}>{trash ? <><h2>휴지통이 비어 있습니다.</h2><p>삭제한 {resource === 'complexes' ? '단지' : '공고'}는 여기에서 다시 복구할 수 있습니다.</p></> : <><h2>표시할 {resource === 'complexes' ? '단지' : '공고'}가 없습니다.</h2><p>검색 조건을 바꾸거나 새 데이터를 등록해 주세요.</p></>}</div>
  const columns: Column[] = [
    { key: 'agencyCode', label: '공급 기관', width: 72, read: item => item.provider },
    { key: 'rentalType', label: '공급 유형', width: 96, read: item => item.rental },
    ...(resource === 'complexes' ? [...complexColumns, { key: 'verificationStatus', label: '검토 상태', width: 112, read: () => null, kind: 'verification' as const }]
      : announcementColumns(items.some(item => item.announcement?.processingStage != null))),
    { key: 'deleted·modified·reviewRequired', label: '확인할 상태', width: 120, read: () => null, kind: 'status' },
  ]
  const title = resource === 'complexes' ? '단지' : '공고'
  // 메일 목록처럼 현재 페이지의 행을 골라 한꺼번에 처리한다.
  const allSelected = Boolean(selection) && items.every(item => selection!.ids.has(item.id))
  const toggle = (id: number) => { if (!selection) return; const next = new Set(selection.ids); if (next.has(id)) next.delete(id); else next.add(id); selection.onChange(next) }
  return <div className={`${styles.scroll} ${fixedHeight ? styles.fixedHeight : ''} ${compact ? styles.compact : ''}`} role="region" tabIndex={0} aria-label={`정제 ${title} 목록 가로 스크롤`}>
    {/* 이름 열은 고정 열을 뺀 남는 폭을 쓰고, 그보다 좁아지면 이름 열 최소 폭을 지키며 가로로 스크롤한다. */}
    <table className={styles.table} aria-label={`정제 ${title} 목록`} style={compact ? undefined : { minWidth: `calc(${columns.reduce((sum, column) => sum + (column.width ?? 0), 0)}px + ${selection ? 'var(--admin-list-inset) + 32px + ' : ''}var(--name-width))` }}>
      <colgroup>{selection && <col className={styles.checkColumn} />}<col data-resource={resource} />{columns.map(column => <col key={column.key} style={{ width: column.width }} />)}</colgroup>
      <thead><tr>{selection && <th scope="col" className={styles.check}><input type="checkbox" aria-label="이 페이지 전체 선택" disabled={selection.disabled} checked={allSelected} onChange={() => selection.onChange(allSelected ? new Set() : new Set(items.map(item => item.id)))} /></th>}<th scope="col">{title}명</th>{columns.map(column => <th key={column.key} scope="col" className={column.kind === 'number' ? styles.number : undefined}>{column.label}</th>)}</tr></thead>
      <tbody>{items.map(item => <tr key={item.id} data-selected={selected === String(item.id) || undefined} data-checked={selection?.ids.has(item.id) || undefined}>
        {selection && <td className={styles.check}><input type="checkbox" aria-label={`${item.name} 선택`} disabled={selection.disabled} checked={selection.ids.has(item.id)} onChange={() => toggle(item.id)} /></td>}
        <th scope="row">{onEdit ? <button type="button" data-admin-navigation disabled={editDisabled} className={styles.inlineEdit} aria-label={`${item.name} 수정`} title={item.name} onClick={() => onEdit(item)}>{item.name}</button> : <Link data-management-id={item.id} aria-current={selected === String(item.id) ? 'page' : undefined} title={item.name} to={`/admin/${resource}/${item.id}${inlineSearch !== undefined ? inlineSearch ? `?${inlineSearch}` : '' : returnTo ? `?returnTo=${encodeURIComponent(returnTo)}` : ''}`}>{item.name}</Link>}
          {!compact && resource === 'complexes' && <span className={styles.rowSubtitle}>{item.subtitle}</span>}
          {!compact && resource === 'announcements' && item.announcement?.attentionReasons && <div className={styles.rowMeta}>
            {item.announcement.attentionReasons.filter(reason => reason !== 'UNCONFIRMED').map(reason => <span key={reason}>{attentionReasons[reason]}</span>)}
          </div>}
          {compact ? <><span className={styles.rowSubtitle}>{item.subtitle}</span><div className={styles.rowMeta}><span>{labels[item.provider] ?? item.provider}</span><span>{labels[item.rental ?? ''] ?? item.rental}</span><ManagementStatus summary={item} />{resource === 'complexes' && <ComplexVerificationBadge status={item.complex?.verificationStatus ?? 'UNREVIEWED'} count={item.complex?.reviewedFieldCount} />}</div></> : null}
        </th>
        {columns.map(column => <td key={column.key} data-field={column.key} className={column.kind === 'number' ? styles.number : undefined}>
          {column.kind === 'status' ? <ManagementStatus summary={item} placeholder="—" /> : column.kind === 'publication' ? <PublicationType summary={item} />
            // 사람이 처리할 '검토 대기'만 배지로 띄우고 나머지 단계는 평문으로 둔다.
            : column.kind === 'stage' && item.announcement?.processingStage === 'REVIEW_PENDING' ? <span className="admin-status" data-tone="review">{processingStages.REVIEW_PENDING}</span> : column.kind === 'verification' ? <ComplexVerificationBadge status={item.complex?.verificationStatus ?? 'UNREVIEWED'} count={item.complex?.reviewedFieldCount} /> : <TextValue value={column.read(item)} />}
        </td>)}
      </tr>)}</tbody>
    </table>
  </div>
}
const complexColumns: Column[] = [
  { key: 'totalHouseholdCount', label: '세대수', width: 88, read: item => item.complex?.totalHouseholdCount, kind: 'number' },
]
/** 처리 단계는 공고 관리 목록만 채운다. 단지 상세의 연결 공고 표처럼 단계가 없는 표에는 열을 두지 않는다. */
const announcementColumns = (withStage: boolean): Column[] => [
  { key: 'applicationStatus', label: '접수 상태', width: 84, read: item => item.announcement?.applicationStatus ? applicationStatuses[item.announcement.applicationStatus] : null },
  ...(withStage ? [{ key: 'processingStage', label: '처리 단계', width: 96, read: (item: ManagementSummary) => processingStages[item.announcement?.processingStage ?? ''], kind: 'stage' as const }] : []),
  { key: 'publicationType', label: '공고 구분', width: 72, read: () => null, kind: 'publication' },
  { key: 'postedDate', label: '게시일', width: 96, read: item => item.announcement ? item.announcement.postedDate : item.subtitle },
  { key: 'applicationPeriod', label: '접수 기간', width: 108, read: item => applicationPeriod(item) },
]
function TextValue({ value }: { value: string | number | boolean | null | undefined }) {
  const text = value === null || value === undefined || value === '' ? '미확인' : labels[String(value)] ?? String(value)
  return <span className={styles.value} title={text}>{text}</span>
}

function applicationPeriod(item: ManagementSummary) {
  const start = item.announcement?.applicationStartDate
  const end = item.announcement?.applicationEndDate
  if (start && end) return `${start} ~ ${end}`
  if (start) return `${start}부터`
  if (end) return `${end}까지`
  return null
}

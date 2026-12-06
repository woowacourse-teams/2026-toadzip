import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigationType } from 'react-router'
import { captureProductEvent, createAnalyticsId } from '../../analytics/productAnalytics'
import type { MarkerHoverAttribution } from '../../analytics/markerHoverAnalytics'
import { useAnalyticsConsent } from '../../analytics/useAnalyticsConsent'
import { consentStore } from '../../privacy/consentStore'
import { captureCampaignStat } from '../../analytics/campaignStats'
// 상세를 연 경로. 분석 속성 entry_point의 허용 값이다.
export type DetailEntryPoint = 'map' | 'list' | 'search' | 'recent' | 'detail' | 'direct' | 'history'
import type { DetailLocationResult } from '../../explorer-location/detailLocation'

interface Visit { key: string | null; id: string; entry: DetailEntryPoint; sent: boolean; counted?: boolean; hover?: MarkerHoverAttribution }

/** Data loaded behind another dialog is not an active visit until the user can see it. */
export function useProductDetailAnalytics({ detailLocation, readyComplexId, readyAnnouncementId }: {
  detailLocation: DetailLocationResult
  readyComplexId: string | null
  readyAnnouncementId: string | null
}) {
  const allowed = useAnalyticsConsent()
  const navigationType = useNavigationType()
  const kind = detailLocation.kind
  const id = kind === 'complex' ? detailLocation.complexId
    : kind === 'announcement' ? detailLocation.announcementId : null
  const key = id === null ? null : `${kind}:${id}`
  const visit = useRef<Visit | null>(null)
  const pending = useRef<{ key: string; entry: DetailEntryPoint; id: string; hover?: MarkerHoverAttribution } | null>(null)
  const [resetVersion, setResetVersion] = useState(0)

  useEffect(() => consentStore.onStop(reason => {
    if (reason === 'pause') return
    if (visit.current) {
      visit.current.id = createAnalyticsId()
      visit.current.sent = false
      visit.current.hover = undefined
    }
    pending.current = null
    // Reset and authentication changes discard queued views. Reobserve the
    // current detail even when new permission precedes an allowed=false render.
    setResetVersion(version => version + 1)
  }), [])

  useEffect(() => {
    if (visit.current === null || visit.current.key !== key) {
      const prepared = pending.current?.key === key ? pending.current : null
      visit.current = {
        key, id: prepared?.id ?? createAnalyticsId(),
        entry: prepared?.entry ?? (visit.current !== null && navigationType === 'POP' ? 'history' : 'direct'),
        sent: false,
        hover: prepared?.hover,
      }
    }
    pending.current = null
    const current = visit.current
    const ready = kind === 'complex' ? readyComplexId === id
      : kind === 'announcement' && readyAnnouncementId === id
    let cancelled = false
    function measure() {
      if (cancelled || id === null) return
      const dialog = document.querySelector<HTMLElement>(kind === 'complex'
        ? '.housing-detail-layer[aria-label^="단지 상세"]'
        : '.housing-detail-layer[aria-label^="공고 상세"]')
      if (dialog) dialog.dataset.detailVisitId = current.id
      if (!ready || !dialog || !isForegroundElement(dialog)) return
      if (!current.counted) {
        current.counted = captureCampaignStat(kind === 'complex' ? 'view_complex' : 'view_announcement',
          { [kind === 'complex' ? 'complex_id' : 'announcement_id']: id })
      }
      if (!allowed || current.sent) return
      current.sent = captureProductEvent(kind === 'complex' ? 'view_complex' : 'view_announcement', {
        ...current.hover,
        [kind === 'complex' ? 'complex_id' : 'announcement_id']: id,
        detail_visit_id: current.id, entry_point: current.entry,
      }, { dedupeKey: `detail:${current.id}` })
    }
    const observer = new MutationObserver(measure)
    observer.observe(document.body, { attributes: true, childList: true, subtree: true,
      attributeFilter: ['open', 'hidden', 'inert', 'aria-hidden', 'class', 'style'] })
    document.addEventListener('visibilitychange', measure)
    window.addEventListener('resize', measure)
    queueMicrotask(measure)
    return () => {
      cancelled = true
      observer.disconnect()
      document.removeEventListener('visibilitychange', measure)
      window.removeEventListener('resize', measure)
    }
  }, [allowed, id, key, kind, navigationType, readyAnnouncementId, readyComplexId, resetVersion])

  const prepare = useCallback((detailKind: 'complex' | 'announcement', detailId: string, entry: DetailEntryPoint,
    hover?: MarkerHoverAttribution) => {
    const target = `${detailKind}:${detailId}`
    const visitId = target === key ? visit.current?.id ?? createAnalyticsId() : createAnalyticsId()
    // Each request describes its own action; an existing visit retains its original attribution.
    const attribution = detailKind === 'complex' && entry === 'map' && hover?.complex_id === detailId ? { ...hover } : undefined
    pending.current = target === key ? null : { key: target, entry, id: visitId, hover: attribution }
    captureProductEvent('detail_open_requested', {
      ...attribution,
      target_type: detailKind, [detailKind === 'complex' ? 'complex_id' : 'announcement_id']: detailId,
      detail_visit_id: visitId, entry_point: entry,
    })
  }, [key])
  const action = useCallback((name: 'detail_closed' | 'detail_back_used') => {
    if (id === null || !visit.current) return
    captureProductEvent(name, {
      target_type: kind, [kind === 'complex' ? 'complex_id' : 'announcement_id']: id,
      detail_visit_id: visit.current.id,
    })
  }, [id, kind])
  return { prepare, action }
}

export function isForegroundElement(element: HTMLElement): boolean {
  if (document.visibilityState !== 'visible' || element.closest('[hidden], [inert], [aria-hidden="true"]')) return false
  if (element instanceof HTMLDialogElement && !element.open) return false
  if ([...document.querySelectorAll('dialog[open], [role="dialog"][aria-modal="true"]')].some(dialog => dialog !== element
    && !dialog.classList.contains('housing-detail-layer') && !element.contains(dialog))) return false
  const rectangle = element.getBoundingClientRect()
  const style = getComputedStyle(element)
  return style.display !== 'none' && style.visibility !== 'hidden' && rectangle.width > 0 && rectangle.height > 0
    && rectangle.bottom > 0 && rectangle.right > 0 && rectangle.top < window.innerHeight && rectangle.left < window.innerWidth
}

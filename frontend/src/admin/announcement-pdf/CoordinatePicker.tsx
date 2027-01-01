import { useEffect, useRef, useState } from 'react'
import { Button } from '../../design-system/components/Button'
import { findRegionBoundaryMetadata } from '../../housing/regionBoundaryCatalog'
import { loadNaverMapsSdk } from '../../maps/naver/loadNaverMapsSdk'
import styles from './PdfCorrection.module.css'

export function CoordinatePicker({ region, onPick }: { region?: string; onPick: (latitude: number, longitude: number) => void }) {
  const [open, setOpen] = useState(false)
  const [error, setError] = useState('')
  const host = useRef<HTMLDivElement>(null)
  const pick = useRef(onPick)
  pick.current = onPick
  useEffect(() => {
    const element = host.current
    if (!open || !element) return
    let disposed = false, cleanup: (() => void) | undefined
    const client = import.meta.env.VITE_NAVER_MAPS_CLIENT_ID?.trim() ?? ''
    if (!client) { setError('지도 사용 설정이 없습니다. 확인한 위도와 경도를 직접 입력하세요.'); return }
    loadNaverMapsSdk(client).then(maps => {
      if (disposed) return
      const point = region && (findRegionBoundaryMetadata(region) ?? findRegionBoundaryMetadata(region.slice(0, 5)))?.representativePoint
      const map = new maps.Map(element, {
        center: point ? new maps.LatLng(point.latitude, point.longitude) : new maps.LatLng(36.4, 127.8),
        zoom: point ? 13 : 7, zoomControl: true,
      })
      let marker: naver.maps.Marker | undefined
      const listener = maps.Event.addListener(map, 'click', (event: naver.maps.PointerEvent) => {
        const position = event.coord as naver.maps.LatLng
        if (marker) marker.setPosition(position)
        else marker = new maps.Marker({ position, map })
        pick.current(position.lat(), position.lng())
      })
      cleanup = () => { maps.Event.removeListener(listener); marker?.setMap(null); map.destroy() }
    }).catch(() => { if (!disposed) setError('지도를 열지 못했습니다. 위도와 경도를 직접 입력하거나 지도를 다시 여세요.') })
    return () => { disposed = true; cleanup?.() }
  }, [open, region])
  return <div className={styles.fullWidth}>
    <Button data-design-system className={styles.secondaryButton} type="button" aria-expanded={open} onClick={() => { setError(''); setOpen(!open) }}>{open ? '지도 닫기' : '지도에서 위치 선택'}</Button>
    {open && (error ? <p role="alert">{error}</p> : <>
      <p>단지 건물을 확대해 누르면 위도와 경도가 채워집니다.</p>
      <div ref={host} className={styles.coordinateMap} role="region" aria-label="단지 위치 선택 지도" />
    </>)}
  </div>
}

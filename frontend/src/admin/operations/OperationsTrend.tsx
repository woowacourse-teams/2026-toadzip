import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import styles from './OperationsHome.module.css'

type Point = { day: string; count: number | null; secondary?: number | null }
type Props = { points: Point[]; label: string; secondaryLabel?: string; priorDay?: Point }

const date = (value: string) => value.slice(5).replace('-', '.')

function metric(label: string, unit: string, current?: number | null, previous?: number | null) {
  const value = current == null ? '미집계' : current.toLocaleString('ko-KR') + unit
  const diff = current == null || previous == null ? null : current - previous
  const change = diff == null ? '전일 비교 불가' : diff === 0 ? '전일과 동일'
    : `전일 대비 ${Math.abs(diff).toLocaleString('ko-KR')}${unit} ${diff > 0 ? '증가' : '감소'}`
  return { label, value, change }
}

export function OperationsTrend({ points, label, secondaryLabel, priorDay }: Props) {
  const [active, setActive] = useState<string | null>(null)
  const selected = points.findIndex(point => point.day === active)
  const visible = selected >= 0
  const tooltip = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => {
    const element = tooltip.current
    if (!element) return
    const align = () => {
      element.style.translate = ''
      const { left, right } = element.getBoundingClientRect()
      const shift = Math.max(8 - left, Math.min(0, document.documentElement.clientWidth - 8 - right))
      element.style.translate = `${shift}px`
    }
    align()
    window.addEventListener('resize', align)
    return () => window.removeEventListener('resize', align)
  }, [selected, points.length])
  useEffect(() => {
    if (!visible) return
    function dismiss(event: KeyboardEvent) {
      if (event.key === 'Escape') setActive(null)
    }
    document.addEventListener('keydown', dismiss)
    return () => document.removeEventListener('keydown', dismiss)
  }, [visible])
  if (!points.length) return <div className={styles.chartEmpty}>미집계</div>
  const max = Math.max(1, ...points.flatMap(point => [point.count ?? 0, point.secondary ?? 0]))
  const position = (selected + 0.5) / points.length * 100
  const rows = points.map((point, index) => {
    const previous = index === 0 ? priorDay : points[index - 1]
    const yesterday = previous && Date.parse(point.day) - Date.parse(previous.day) === 86_400_000 ? previous : null
    return secondaryLabel
      ? [metric(label, '건', point.count, yesterday?.count), metric(secondaryLabel, '건', point.secondary, yesterday?.secondary)]
      : [metric(label, '명', point.count, yesterday?.count)]
  })
  return <div className={styles.chart}>
    <div className={styles.chartLegend}><span><i />{label}</span>{secondaryLabel ? <span><i className={styles.secondary} />{secondaryLabel}</span> : null}</div>
    <div className={styles.chartBars} data-days={points.length} role="group" aria-label={`${label}${secondaryLabel ? `·${secondaryLabel}` : ''} 일별 추이`}
      onPointerLeave={() => setActive(null)} onBlur={() => setActive(null)}>
      {points.map((point, index) => <button key={point.day} type="button" data-design-system=""
        aria-label={`${date(point.day)} ${rows[index].map(row => `${row.label} ${row.value}, ${row.change}`).join(', ')}`}
        tabIndex={index === (selected < 0 ? points.length - 1 : selected) ? 0 : -1}
        onPointerEnter={() => setActive(point.day)} onFocus={() => setActive(point.day)} onClick={() => setActive(point.day)}
        onKeyDown={event => {
          if (event.key === 'ArrowLeft' || event.key === 'ArrowRight') {
            const next = event.key === 'ArrowLeft' ? event.currentTarget.previousElementSibling : event.currentTarget.nextElementSibling
            if (next instanceof HTMLButtonElement) next.focus()
          }
        }}>
        <i data-missing={point.count === null} style={{ height: point.count === null ? '100%' : `${point.count / max * 100}%` }} />
        {secondaryLabel ? <i className={styles.secondary} data-missing={point.secondary == null} style={{ height: point.secondary == null ? '100%' : `${point.secondary / max * 100}%` }} /> : null}
      </button>)}
      {visible && <div ref={tooltip} role="tooltip" className={styles.chartTooltip} style={{ left: `${position}%` }}>
        <time dateTime={points[selected].day}>{date(points[selected].day)}</time>
        {rows[selected].map(row => <div key={row.label}><span>{row.label} {row.value}</span><span>{row.change}</span></div>)}
      </div>}
    </div>
    <div className={styles.chartAxis}><time>{date(points[0].day)}</time><time>{date(points[Math.floor(points.length / 2)].day)}</time><time>{date(points[points.length - 1].day)}</time></div>
    <div className={styles.srOnly}><table><caption>{label} 일별 집계</caption><thead><tr><th>날짜</th><th>{label}</th>{secondaryLabel ? <th>{secondaryLabel}</th> : null}</tr></thead><tbody>{points.map(point => <tr key={point.day}><th>{point.day}</th><td>{point.count ?? '미집계'}</td>{secondaryLabel ? <td>{point.secondary ?? '미집계'}</td> : null}</tr>)}</tbody></table></div>
  </div>
}

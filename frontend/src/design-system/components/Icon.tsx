import type { SVGProps } from 'react'
import styles from './Icon.module.css'

interface IconDefinition {
  readonly paths: readonly string[]
  readonly tone?: string
  readonly solidAccent?: string
}

const ADMIN_GEAR =
  'M16 10.4 C16.87 10.4 17.4 11.43 18.02 11.79 C18.65 12.15 19.81 12.09 20.24 12.85 C20.68 13.61 20.05 14.58 20.05 15.3 C20.05 16.02 20.68 16.99 20.24 17.75 C19.81 18.51 18.65 18.45 18.02 18.81 C17.4 19.17 16.87 20.2 16 20.2 C15.13 20.2 14.6 19.17 13.98 18.81 C13.35 18.45 12.19 18.51 11.76 17.75 C11.32 16.99 11.95 16.02 11.95 15.3 C11.95 14.58 11.32 13.61 11.76 12.85 C12.19 12.09 13.35 12.15 13.97 11.79 C14.6 11.43 15.13 10.4 16 10.4 Z'

const NOTICE_BODY =
  'M5.9 10.6 C8.8 10.0 12.0 7.8 14.2 5.4 C15.3 4.3 17.0 4.7 17.8 6.1 C19.2 8.7 20.0 11.9 19.7 14.7 C19.5 16.2 18.0 17.1 16.6 16.5 C13.8 15.2 10.3 14.4 6.9 14.9 A2.21 2.21 0 0 1 5.9 10.6 Z'

const BOOKMARK_BODY =
  'M5.5 6.0 A2.5 2.5 0 0 1 8.0 3.5 H16.0 A2.5 2.5 0 0 1 18.5 6.0 V19.3 A1.15 1.15 0 0 1 16.72 20.26 L12.7 17.55 Q12.0 17.08 11.3 17.55 L7.28 20.26 A1.15 1.15 0 0 1 5.5 19.3 Z'

const BELL_DOME =
  'M6.8 9.6 A5.2 5.2 0 0 1 17.2 9.6 V12.5 C17.2 13.8 18.0 15.1 18.9 16.0 C19.4 16.55 19.05 17.4 18.3 17.4 H5.7 C4.95 17.4 4.6 16.55 5.1 16.0 C6.0 15.1 6.8 13.8 6.8 12.5 Z'

const CHAT_BODY =
  'M3.8 7.0 A2.5 2.5 0 0 1 6.3 4.5 H17.7 A2.5 2.5 0 0 1 20.2 7.0 V14.2 A2.5 2.5 0 0 1 17.7 16.7 H9.2 L5.3 19.9 A0.9 0.9 0 0 1 3.8 19.2 Z'

const INBOX_TRAY =
  'M4.0 12.6 H8.1 Q8.9 12.6 9.3 13.3 L9.9 14.5 Q10.3 15.2 11.1 15.2 H12.9 Q13.7 15.2 14.1 14.5 L14.7 13.3 Q15.1 12.6 15.9 12.6 H20.0'

/**
 * 공공주택 복덕방 처마(Maru) 아이콘 시스템.
 * 24×24 키라인, 1.8px 둥근 선(R=2.5 외곽 / R=1.5 보조)과 선택 상태 민트 듀오톤을 통일한다.
 */
const ICONS = {
  notice: {
    paths: [
      NOTICE_BODY,
      'M7.7 14.8 L9.1 18.5 A1.65 1.65 0 0 0 12.2 17.4 L11.1 14.8',
    ],
    tone: NOTICE_BODY,
  },
  building: {
    paths: [
      'M2.5 20.2 H21.5 M3.6 20.2 V6.2 A2.2 2.2 0 0 1 5.8 4.0 H11.6 A2.2 2.2 0 0 1 13.8 6.2 V20.2 M13.8 9.6 H18.4 A2.0 2.0 0 0 1 20.4 11.6 V20.2 M7.0 7.8 H7.1 M10.4 7.8 H10.5 M7.0 11.4 H7.1 M10.4 11.4 H10.5 M7.0 20.2 V16.8 A1.7 1.7 0 0 1 10.4 16.8 V20.2 M17.1 13.4 H17.2 M17.1 16.6 H17.2',
    ],
    tone: 'M3.6 20.2 V6.2 A2.2 2.2 0 0 1 5.8 4.0 H11.6 A2.2 2.2 0 0 1 13.8 6.2 V20.2 Z',
  },
  clock: {
    paths: [
      'M4.66 10.03 A7.6 7.6 0 1 1 4.95 14.85 M4.66 7.03 V10.03 H7.66 M12.0 8.3 V12.0 L14.5 13.6',
    ],
    tone: 'M4.66 10.03 A7.6 7.6 0 1 1 4.95 14.85 Q5.1 12.4 4.66 10.03 Z',
  },
  save: {
    paths: [BOOKMARK_BODY],
    tone: BOOKMARK_BODY,
  },
  bell: {
    // 첫 번째 path가 종 본체이므로 신청 상태 채움(path:first-child) 계약과 호환된다.
    paths: [BELL_DOME, 'M9.6 17.4 A2.4 2.4 0 0 0 14.4 17.4'],
    tone: BELL_DOME,
  },
  inbox: {
    paths: [
      `M4.0 6.5 A2.5 2.5 0 0 1 6.5 4.0 H17.5 A2.5 2.5 0 0 1 20.0 6.5 V17.5 A2.5 2.5 0 0 1 17.5 20.0 H6.5 A2.5 2.5 0 0 1 4.0 17.5 Z ${INBOX_TRAY}`,
    ],
    tone: `${INBOX_TRAY} V17.5 A2.5 2.5 0 0 1 17.5 20.0 H6.5 A2.5 2.5 0 0 1 4.0 17.5 Z`,
  },
  chat: {
    paths: [CHAT_BODY, 'M8.2 9.1 H15.8 M8.2 12.3 H13.0'],
    tone: CHAT_BODY,
  },
  user: {
    paths: [
      'M15.5 7.7 A3.5 3.5 0 1 1 8.5 7.7 A3.5 3.5 0 1 1 15.5 7.7 Z M5.1 19.7 V18.1 A6.9 6.9 0 0 1 18.9 18.1 V19.7',
    ],
    tone: 'M15.5 7.7 A3.5 3.5 0 1 1 8.5 7.7 A3.5 3.5 0 1 1 15.5 7.7 Z M5.1 19.7 V18.1 A6.9 6.9 0 0 1 18.9 18.1 V19.7 Z',
  },
  admin: {
    paths: [
      `M12.8 7.3 A3.3 3.3 0 1 1 6.2 7.3 A3.3 3.3 0 1 1 12.8 7.3 Z M3.3 19.1 V16.8 A6.2 6.2 0 0 1 11.5 10.9 ${ADMIN_GEAR} M17.55 15.3 A1.55 1.55 0 1 1 14.45 15.3 A1.55 1.55 0 1 1 17.55 15.3 Z`,
    ],
    tone: ADMIN_GEAR,
  },
  search: {
    paths: ['M17.4 10.6 A6.8 6.8 0 1 1 3.8 10.6 A6.8 6.8 0 1 1 17.4 10.6 Z M15.45 15.45 L20.0 20.0'],
    tone: 'M17.4 10.6 A6.8 6.8 0 1 1 3.8 10.6 A6.8 6.8 0 1 1 17.4 10.6 Z',
  },
  tune: {
    paths: [
      'M3.5 8.2 H6.2 M10.8 8.2 H20.5 M3.5 15.8 H13.2 M17.8 15.8 H20.5 M10.8 8.2 A2.3 2.3 0 1 1 6.2 8.2 A2.3 2.3 0 1 1 10.8 8.2 Z M17.8 15.8 A2.3 2.3 0 1 1 13.2 15.8 A2.3 2.3 0 1 1 17.8 15.8 Z',
    ],
    tone: 'M10.8 8.2 A2.3 2.3 0 1 1 6.2 8.2 A2.3 2.3 0 1 1 10.8 8.2 Z M17.8 15.8 A2.3 2.3 0 1 1 13.2 15.8 A2.3 2.3 0 1 1 17.8 15.8 Z',
  },
  sort: {
    paths: [
      'M8.2 18.4 V5.6 M5.4 8.4 L7.7 6.1 Q8.2 5.6 8.7 6.1 L11.0 8.4 M15.8 5.6 V18.4 M13.0 15.6 L15.3 17.9 Q15.8 18.4 16.3 17.9 L18.6 15.6',
    ],
  },
  reset: {
    paths: ['M5.46 10.13 A6.8 6.8 0 1 1 5.79 14.77 M5.46 7.23 V10.13 H8.36'],
  },
  calendar: {
    paths: [
      'M3.8 7.7 A2.5 2.5 0 0 1 6.3 5.2 H17.7 A2.5 2.5 0 0 1 20.2 7.7 V17.7 A2.5 2.5 0 0 1 17.7 20.2 H6.3 A2.5 2.5 0 0 1 3.8 17.7 Z M8.2 3.3 V5.8 M15.8 3.3 V5.8 M3.8 10.0 H20.2 M7.8 15.1 H12.2 M15.8 15.1 H16.0',
    ],
    tone: 'M3.8 7.7 A2.5 2.5 0 0 1 6.3 5.2 H17.7 A2.5 2.5 0 0 1 20.2 7.7 V10.0 H3.8 Z',
  },
  doc: {
    paths: [
      'M5.0 6.0 A2.5 2.5 0 0 1 7.5 3.5 H13.5 L19.0 9.0 V18.0 A2.5 2.5 0 0 1 16.5 20.5 H7.5 A2.5 2.5 0 0 1 5.0 18.0 Z M13.5 3.5 V7.5 A1.5 1.5 0 0 0 15.0 9.0 H19.0 M8.5 13.0 H15.5 M8.5 16.4 H13.0',
    ],
    tone: 'M5.0 6.0 A2.5 2.5 0 0 1 7.5 3.5 H13.5 V7.5 A1.5 1.5 0 0 0 15.0 9.0 H19.0 V18.0 A2.5 2.5 0 0 1 16.5 20.5 H7.5 A2.5 2.5 0 0 1 5.0 18.0 Z',
  },
  list: {
    paths: ['M4.6 6.8 H4.7 M4.6 12.0 H4.7 M4.6 17.2 H4.7 M8.8 6.8 H19.4 M8.8 12.0 H19.4 M8.8 17.2 H19.4'],
  },
  map: {
    paths: [
      'M3.6 7.3 Q3.6 6.0 4.8 5.55 L8.3 4.3 Q9.2 4.0 10.1 4.3 L13.9 5.7 Q14.8 6.0 15.7 5.7 L19.1 4.45 Q20.4 4.0 20.4 5.35 V16.7 Q20.4 18.0 19.2 18.45 L15.7 19.7 Q14.8 20.0 13.9 19.7 L10.1 18.3 Q9.2 18.0 8.3 18.3 L4.9 19.55 Q3.6 20.0 3.6 18.65 Z M9.2 4.2 V18.1 M14.8 5.9 V19.8',
    ],
    tone: 'M9.2 4.2 L14.8 5.9 V19.8 L9.2 18.1 Z',
  },
  center: {
    paths: [
      'M18.8 12.0 A6.8 6.8 0 1 1 5.2 12.0 A6.8 6.8 0 1 1 18.8 12.0 Z M12.0 3.2 V5.2 M12.0 18.8 V20.8 M3.2 12.0 H5.2 M18.8 12.0 H20.8',
    ],
    solidAccent: 'M15.4 12.0 A3.4 3.4 0 1 1 8.6 12.0 A3.4 3.4 0 1 1 15.4 12.0 Z',
    tone: 'M18.8 12.0 A6.8 6.8 0 1 1 5.2 12.0 A6.8 6.8 0 1 1 18.8 12.0 Z',
  },
  pin: {
    paths: ['M12.0 20.6 C9.4 18.2 5.4 14.2 5.4 9.9 A6.6 6.6 0 0 1 18.6 9.9 C18.6 14.2 14.6 18.2 12.0 20.6 Z M14.3 10.0 A2.3 2.3 0 1 1 9.7 10.0 A2.3 2.3 0 1 1 14.3 10.0 Z'],
    tone: 'M14.3 10.0 A2.3 2.3 0 1 1 9.7 10.0 A2.3 2.3 0 1 1 14.3 10.0 Z',
  },
  plus: {
    paths: ['M12.0 6.0 V18.0 M6.0 12.0 H18.0'],
  },
  minus: {
    paths: ['M6.0 12.0 H18.0'],
  },
  check: {
    paths: ['M5.5 12.4 L9.1 16.0 Q9.8 16.7 10.5 16.0 L18.5 7.6'],
  },
  left: {
    paths: ['M14.5 6.4 L9.8 11.1 Q8.9 12.0 9.8 12.9 L14.5 17.6'],
  },
  right: {
    paths: ['M9.5 6.4 L14.2 11.1 Q15.1 12.0 14.2 12.9 L9.5 17.6'],
  },
  down: {
    paths: ['M6.4 9.5 L11.1 14.2 Q12.0 15.1 12.9 14.2 L17.6 9.5'],
  },
  up: {
    paths: ['M6.4 14.5 L11.1 9.8 Q12.0 8.9 12.9 9.8 L17.6 14.5'],
  },
  close: {
    paths: ['M6.8 6.8 L17.2 17.2 M17.2 6.8 L6.8 17.2'],
  },
} satisfies Record<string, IconDefinition>

export type IconName = keyof typeof ICONS

export interface IconProps extends Omit<SVGProps<SVGSVGElement>, 'children' | 'name'> {
  readonly name: IconName
  readonly size?: number
  readonly active?: boolean
  readonly filled?: boolean
}

export function Icon({
  name,
  size,
  active = false,
  filled = false,
  className,
  ...props
}: IconProps) {
  const icon: IconDefinition = ICONS[name]
  return (
    <svg
      aria-hidden="true"
      focusable="false"
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      {...props}
      className={className ? `${styles.root} ${className}` : styles.root}
    >
      {active && !filled && icon.tone && <path className={styles.tone} d={icon.tone} />}
      {icon.paths.map((d, index) => (
        <path key={index} d={d} fill={filled && index === 0 ? 'currentColor' : undefined} />
      ))}
      {icon.solidAccent && <path className={styles.solid} d={icon.solidAccent} />}
    </svg>
  )
}

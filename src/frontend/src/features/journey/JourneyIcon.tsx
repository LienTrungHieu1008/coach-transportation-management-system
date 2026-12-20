import type { ReactNode } from 'react'

export type JourneyIconName =
  | 'bus'
  | 'search'
  | 'pin'
  | 'clock'
  | 'seat'
  | 'spark'
  | 'steering'
  | 'refresh'
  | 'info'
  | 'alert'
  | 'arrowRight'
  | 'arrowLeft'
  | 'arrowUpRight'
  | 'calendar'
  | 'bell'
  | 'reset'
  | 'check'
  | 'close'
  | 'swap'
  | 'user'
  | 'chevronDown'
  | 'logout'
  | 'menu'
  | 'play'
  | 'plus'
  | 'eye'
  | 'eyeOff'
  | 'logout'
  | 'camera'
  | 'mail'
  | 'phone'
  | 'shield'

const paths: Record<JourneyIconName, ReactNode> = {
  bus: <><path d="M5 17V6.5A2.5 2.5 0 0 1 7.5 4h9A2.5 2.5 0 0 1 19 6.5V17"/><path d="M5 10h14M7 17v2m10-2v2M7.5 14h.01M16.5 14h.01M5 17h14l1 2H4l1-2Z"/></>,
  search: <><circle cx="10.8" cy="10.8" r="6.3"/><path d="m16 16 4 4"/></>,
  pin: <><path d="M19 10c0 5-7 11-7 11S5 15 5 10a7 7 0 1 1 14 0Z"/><circle cx="12" cy="10" r="2.2"/></>,
  clock: <><circle cx="12" cy="12" r="8.5"/><path d="M12 7v5l3.5 2"/></>,
  seat: <><path d="M7 13V6.5A2.5 2.5 0 0 1 9.5 4H13a2 2 0 0 1 2 2v5M7 10l2 7h9a2 2 0 0 0 2-2v-1a2 2 0 0 0-2-2H7Zm2 7v3m9-3v3"/></>,
  spark: <><path d="m12 3 1.4 5.6L19 10l-5.6 1.4L12 17l-1.4-5.6L5 10l5.6-1.4L12 3Z"/><path d="M19 16 .7 2.3L22 19l-2.3.7L19 22l-.7-2.3L16 19l2.3-.7L19 16Z"/></>,
  steering: <><circle cx="12" cy="12" r="8.5"/><circle cx="12" cy="12" r="2.1"/><path d="M4 9.5 10 11m10-1.5L14 11m-2 3v6"/></>,
  refresh: <><path d="M20 11a8 8 0 1 0 2 5.3"/><path d="M20 4v7h-7"/></>,
  info: <><circle cx="12" cy="12" r="9"/><path d="M12 16v-4"/><path d="M12 8h.01"/></>,
  alert: <><path d="M12 9v4"/><path d="M12 17h.01"/><path d="M10.3 3.9 2.6 17.2A2 2 0 0 0 4.3 20h15.4a2 2 0 0 0 1.7-2.8L13.7 3.9a2 2 0 0 0-3.4 0Z"/></>,
  arrowRight: <><path d="M5 12h14"/><path d="m13 6 6 6-6 6"/></>,
  arrowLeft: <><path d="M19 12H5"/><path d="m11 18-6-6 6-6"/></>,
  arrowUpRight: <><path d="M7 17 17 7"/><path d="M8 7h9v9"/></>,
  calendar: <><rect x="3.5" y="5" width="17" height="15.5" rx="2.5"/><path d="M8 3.5v3M16 3.5v3M3.5 9.5h17"/></>,
  bell: <><path d="M18 8a6 6 0 1 0-12 0c0 7-3 8.5-3 8.5h18s-3-1.5-3-8.5"/><path d="M13.7 20a2 2 0 0 1-3.4 0"/></>,
  reset: <><path d="M3 12a9 9 0 1 0 3-6.7L3 8"/><path d="M3 3v5h5"/></>,
  check: <><path d="M5 12.5 9.5 17 19 7.5"/></>,
  close: <><path d="M6 6l12 12M18 6 6 18"/></>,
  swap: <><path d="M7 16V4m0 0-3 3m3-3 3 3M17 8v12m0 0-3-3m3 3 3-3"/></>,
  user: <><circle cx="12" cy="8.5" r="3.5"/><path d="M5 19.5c1.6-3 4.1-4.5 7-4.5s5.4 1.5 7 4.5"/></>,
  chevronDown: <path d="m6 9 6 6 6-6" />,
  logout: <path d="M10 4H4v16h6m-1-8h12m-5-5 5 5-5 5" />,
  menu: <><path d="M4 7h16M4 12h16M4 17h16"/></>,
  play: <><polygon points="7 5 19 12 7 19 7 5" fill="currentColor" stroke="none"/></>,
  plus: <><path d="M12 5v14M5 12h14"/></>,
  eye: <><path d="M2 12s3.6-6.5 10-6.5S22 12 22 12s-3.6 6.5-10 6.5S2 12 2 12Z"/><circle cx="12" cy="12" r="2.8"/></>,
  eyeOff: <><path d="M10.6 5.6A10.6 10.6 0 0 1 12 5.5c6.4 0 10 6.5 10 6.5a18.2 18.2 0 0 1-3.1 4.1"/><path d="M6.4 6.4A18 18 0 0 0 2 12s3.6 6.5 10 6.5a10 10 0 0 0 4.6-1.1"/><path d="m3 3 18 18"/><path d="M9.9 9.9a2.8 2.8 0 0 0 4.2 4.2"/></>,
  logout: <><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><path d="m16 17 5-5-5-5"/><path d="M21 12H9"/></>,
  camera: <><path d="M4 8.5A2.5 2.5 0 0 1 6.5 6H9l1.5-2h3L15 6h2.5A2.5 2.5 0 0 1 20 8.5v9a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 17.5v-9Z"/><circle cx="12" cy="12.5" r="3.2"/></>,
  mail: <><rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="m4 7 8 6 8-6"/></>,
  phone: <><path d="M22 16.9v3a2 2 0 0 1-2.2 2 19.8 19.8 0 0 1-8.6-3.1 19.5 19.5 0 0 1-6-6 19.8 19.8 0 0 1-3.1-8.6A2 2 0 0 1 4.1 2h3a2 2 0 0 1 2 1.7c.1 1 .4 2 .7 2.8a2 2 0 0 1-.4 2.1L8.1 9.9a16 16 0 0 0 6 6l1.3-1.3a2 2 0 0 1 2.1-.4c.9.3 1.8.6 2.8.7a2 2 0 0 1 1.7 2Z"/></>,
  shield: <><path d="M12 3 4.5 6.5v5.3c0 4.8 3.2 9.1 7.5 10.2 4.3-1.1 7.5-5.4 7.5-10.2V6.5L12 3Z"/><path d="m9.5 12.5 1.8 1.8 3.7-3.8"/></>,
}

export function JourneyIcon({ name, className }: { name: JourneyIconName; className?: string }) {
  return (
    <svg
      className={className}
      aria-hidden="true"
      focusable="false"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {paths[name]}
    </svg>
  )
}

import type { Label } from './staffCheckInLabels'

/** Status = colour + Vietnamese text + dot, never colour alone (UI context P1.4). */
export function StatusChip({ label }: { label: Label }) {
  return <span className="staff-ci-chip" data-tone={label.tone}>
    <span className="staff-ci-chip-dot" aria-hidden="true" />
    <span>{label.text}</span>
  </span>
}

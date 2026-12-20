import type { StopOption } from '../../shared/api/journeyTypes'

export function normalizeStopSearchText(value: string): string {
  return value
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/đ/g, 'd')
    .replace(/Đ/g, 'D')
    .toLowerCase()
    .trim()
}

export function findMatchingStop(stops: StopOption[], query: string): StopOption | null {
  const normalizedQuery = normalizeStopSearchText(query)
  if (!normalizedQuery) return null

  return (
    stops.find(stop => normalizeStopSearchText(stop.name) === normalizedQuery) ??
    stops.find(stop => {
      const normalizedStop = normalizeStopSearchText(stop.name)
      return normalizedStop.includes(normalizedQuery) || normalizedQuery.includes(normalizedStop)
    }) ??
    null
  )
}

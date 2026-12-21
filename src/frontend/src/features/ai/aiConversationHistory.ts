import type { CustomerSupportResponse } from '../../shared/api/aiSupportTypes'
import type { AiConversationTurn, TripRecommendationResponse } from '../../shared/api/aiTypes'

export const MAX_HISTORY_TURNS = 8

const BOOKING_REF_PATTERN = /\bBK-[A-Za-z0-9-]{2,61}\b/i

export function containsBookingRef(text: string): boolean {
  return BOOKING_REF_PATTERN.test(text)
}

export function formatTripAssistantTurn(response: TripRecommendationResponse): string {
  const parts: string[] = []
  const criteria = response.understoodCriteria ?? response.appliedCriteria
  if (criteria) {
    if (criteria.fromStopName) parts.push(`Đón: ${criteria.fromStopName}`)
    if (criteria.toStopName) parts.push(`Trả: ${criteria.toStopName}`)
    if (criteria.boardingDate) parts.push(`Ngày: ${criteria.boardingDate}`)
    if (criteria.earliestBoardingTime || criteria.latestBoardingTime) {
      parts.push(`Giờ: ${criteria.earliestBoardingTime ?? '...'}–${criteria.latestBoardingTime ?? '...'}`)
    }
    if (criteria.maxFareAmountVnd !== null) {
      parts.push(`Ngân sách tối đa: ${criteria.maxFareAmountVnd} VND`)
    }
    if (criteria.vehicleType) parts.push(`Loại xe: ${criteria.vehicleType}`)
  }
  const combined =
    parts.length > 0
      ? `${response.message} [Tiêu chí đã ghi nhận: ${parts.join(', ')}]`
      : response.message
  return combined.slice(0, 750)
}

export function formatSupportAssistantTurn(response: CustomerSupportResponse): string {
  if (response.bookingFacts) {
    return ''
  }
  return response.answer.trim().slice(0, 600)
}

export function trimHistory(turns: AiConversationTurn[]): AiConversationTurn[] {
  if (turns.length <= MAX_HISTORY_TURNS) {
    return turns
  }
  return turns.slice(-MAX_HISTORY_TURNS)
}

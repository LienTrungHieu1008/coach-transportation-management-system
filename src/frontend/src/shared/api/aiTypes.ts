export type AiConversationTurn = {
  role: 'user' | 'assistant'
  text: string
}

export type AppliedCriteria = {
  fromStopId: string
  fromStopName: string
  toStopId: string
  toStopName: string
  boardingDate: string
  earliestBoardingTime: string | null
  latestBoardingTime: string | null
  maxFareAmountVnd: number | null
  vehicleType: string | null
}

export type UnderstoodCriteria = {
  fromStopName: string | null
  toStopName: string | null
  boardingDate: string | null
  earliestBoardingTime: string | null
  latestBoardingTime: string | null
  maxFareAmountVnd: number | null
  vehicleType: string | null
}

export type RecommendedTrip = {
  tripId: string
  routeName: string
  fromStopId: string
  fromStopName: string
  toStopId: string
  toStopName: string
  boardingTime: string
  alightingTime: string
  vehicleType: string
  fareAmountVnd: number
  bookingClosesAt: string
}

export type TripRecommendationResponse = {
  requestId: string
  status: 'Success' | 'Clarification'
  sourceType: string
  sourceRef: string
  message: string
  reason: string | null
  appliedCriteria: AppliedCriteria | null
  understoodCriteria: UnderstoodCriteria | null
  missingFields: string[]
  invalidFields: string[]
  trips: RecommendedTrip[]
  suggestedUseCase: string | null
}

function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

function isString(value: unknown): value is string {
  return typeof value === 'string'
}

function isNullableString(value: unknown): value is string | null {
  return value === null || value === undefined || typeof value === 'string'
}

function isNullableNumber(value: unknown): value is number | null {
  return value === null || value === undefined || (typeof value === 'number' && Number.isFinite(value))
}

function isStringArray(value: unknown): value is string[] {
  return Array.isArray(value) && value.every(isString)
}

function isRecommendedTrip(value: unknown): value is RecommendedTrip {
  return (
    isObject(value) &&
    isString(value.tripId) &&
    isString(value.routeName) &&
    isString(value.fromStopId) &&
    isString(value.fromStopName) &&
    isString(value.toStopId) &&
    isString(value.toStopName) &&
    isString(value.boardingTime) &&
    isString(value.alightingTime) &&
    isString(value.vehicleType) &&
    typeof value.fareAmountVnd === 'number' &&
    Number.isFinite(value.fareAmountVnd) &&
    isString(value.bookingClosesAt)
  )
}

function isAppliedCriteria(value: unknown): value is AppliedCriteria {
  return (
    isObject(value) &&
    isString(value.fromStopId) &&
    isString(value.fromStopName) &&
    isString(value.toStopId) &&
    isString(value.toStopName) &&
    isString(value.boardingDate) &&
    isNullableString(value.earliestBoardingTime) &&
    isNullableString(value.latestBoardingTime) &&
    isNullableNumber(value.maxFareAmountVnd) &&
    isNullableString(value.vehicleType)
  )
}

function isUnderstoodCriteria(value: unknown): value is UnderstoodCriteria {
  return (
    isObject(value) &&
    isNullableString(value.fromStopName) &&
    isNullableString(value.toStopName) &&
    isNullableString(value.boardingDate) &&
    isNullableString(value.earliestBoardingTime) &&
    isNullableString(value.latestBoardingTime) &&
    isNullableNumber(value.maxFareAmountVnd) &&
    isNullableString(value.vehicleType)
  )
}

export function isTripRecommendationResponse(value: unknown): value is TripRecommendationResponse {
  if (!isObject(value)) return false
  if (!isString(value.requestId)) return false
  if (value.status !== 'Success' && value.status !== 'Clarification') return false
  if (!isString(value.sourceType) || !isString(value.sourceRef) || !isString(value.message)) return false
  if (!isNullableString(value.reason) || !isNullableString(value.suggestedUseCase)) return false
  if (value.appliedCriteria !== null && value.appliedCriteria !== undefined && !isAppliedCriteria(value.appliedCriteria)) {
    return false
  }
  if (value.understoodCriteria !== null && value.understoodCriteria !== undefined && !isUnderstoodCriteria(value.understoodCriteria)) {
    return false
  }
  if (!isStringArray(value.missingFields) || !isStringArray(value.invalidFields)) return false
  if (!Array.isArray(value.trips) || !value.trips.every(isRecommendedTrip)) return false
  return true
}

import { apiRequest } from './httpClient'
import { isTripRecommendationResponse, type TripRecommendationResponse } from './aiTypes'

export const aiApi = {
  recommendTrips(message: string, signal?: AbortSignal): Promise<TripRecommendationResponse> {
    return apiRequest<TripRecommendationResponse>('/ai/trip-recommendations', {
      method: 'POST',
      body: { message },
      signal,
      guard: isTripRecommendationResponse,
    })
  },
}

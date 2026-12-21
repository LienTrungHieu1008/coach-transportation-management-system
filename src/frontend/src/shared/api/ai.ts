import { apiRequest } from './httpClient'
import {
  isTripRecommendationResponse,
  type AiConversationTurn,
  type TripRecommendationResponse,
} from './aiTypes'

export const aiApi = {
  recommendTrips(
    message: string,
    signal?: AbortSignal,
    history?: AiConversationTurn[],
  ): Promise<TripRecommendationResponse> {
    const body = history && history.length > 0 ? { message, history } : { message }
    return apiRequest<TripRecommendationResponse>('/ai/trip-recommendations', {
      method: 'POST',
      body,
      signal,
      guard: isTripRecommendationResponse,
    })
  },
}

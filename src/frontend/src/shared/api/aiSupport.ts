import { apiRequest } from './httpClient'
import {
  isCustomerSupportResponse,
  type CustomerSupportRequest,
  type CustomerSupportResponse,
} from './aiSupportTypes'

export function askCustomerSupport(
  request: CustomerSupportRequest,
  signal?: AbortSignal,
): Promise<CustomerSupportResponse> {
  const body =
    request.history && request.history.length > 0
      ? {
          message: request.message,
          tripId: request.tripId ?? null,
          bookingReference: request.bookingReference ?? null,
          history: request.history,
        }
      : {
          message: request.message,
          tripId: request.tripId ?? null,
          bookingReference: request.bookingReference ?? null,
        }
  return apiRequest<CustomerSupportResponse>('/ai/support', {
    method: 'POST',
    body,
    signal,
    guard: isCustomerSupportResponse,
  })
}

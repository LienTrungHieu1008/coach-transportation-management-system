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
  return apiRequest<CustomerSupportResponse>('/ai/support', {
    method: 'POST',
    body: {
      message: request.message,
      tripId: request.tripId ?? null,
      bookingReference: request.bookingReference ?? null,
    },
    signal,
    guard: isCustomerSupportResponse,
  })
}

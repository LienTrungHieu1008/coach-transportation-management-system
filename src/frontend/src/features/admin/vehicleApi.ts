import { apiRequest } from '../../shared/api/httpClient'

export type SeatPosition = { label: string; deck: number; row: number; column: number }
export type VehicleTemplate = { templateCode: string; displayName: string; capacity: number; seats: SeatPosition[] }
export type VehicleSummary = {
  vehicleId: string
  vehicleCode: string
  licensePlate: string
  templateCode: string
  capacity: number
  isActive: boolean
  everAssignedToTrip: boolean
}
export type VehicleDetail = VehicleSummary & {
  seatLayoutId: string
  seats: (SeatPosition & { physicalSeatId: string })[]
}
export type VehicleInput = Pick<VehicleSummary, 'vehicleCode' | 'licensePlate' | 'templateCode'>

export const vehicleApi = {
  list: (signal?: AbortSignal) => apiRequest<VehicleSummary[]>('/admin/vehicles', { signal }),
  templates: (signal?: AbortSignal) => apiRequest<VehicleTemplate[]>('/admin/vehicle-layout-templates', { signal }),
  detail: (id: string, signal?: AbortSignal) => apiRequest<VehicleDetail>(`/admin/vehicles/${id}`, { signal }),
  create: (body: VehicleInput) => apiRequest<VehicleDetail>('/admin/vehicles', { method: 'POST', body }),
  update: (id: string, body: Partial<VehicleInput & { isActive: boolean }>) =>
    apiRequest<VehicleDetail>(`/admin/vehicles/${id}`, { method: 'PATCH', body }),
  remove: (id: string) => apiRequest<void>(`/admin/vehicles/${id}`, { method: 'DELETE', expectEmpty: true }),
}

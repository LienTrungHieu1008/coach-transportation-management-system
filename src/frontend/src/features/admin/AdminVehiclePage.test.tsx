import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { AdminVehiclePage } from './AdminVehiclePage'
import { csrfManager } from '../../shared/api/httpClient'
import type { VehicleDetail } from './vehicleApi'

const seats = [{ label: 'API-01', deck: 0, row: 2, column: 3 }]
const sleeperSeats = [0, 1].flatMap(deck => Array.from({ length: 17 }, (_, index) => ({
  label: `${deck === 0 ? 'L' : 'U'}${String(index + 1).padStart(2, '0')}`,
  deck, row: Math.floor(index / 3), column: (index % 3) * 2,
})))
const templates = [
  { templateCode: 'LIMO_16', displayName: 'Limousine 16 chỗ', capacity: 16, seats },
  { templateCode: 'SEATED_29', displayName: 'Ghế ngồi 29 chỗ', capacity: 29, seats },
  { templateCode: 'SLEEPER_34', displayName: 'Giường nằm 34 chỗ', capacity: 34, seats: sleeperSeats },
  { templateCode: 'SEATED_45', displayName: 'Ghế ngồi 45 chỗ', capacity: 45, seats },
]
const vehicle: VehicleDetail = {
  vehicleId: 'v1', vehicleCode: 'BUS1', licensePlate: '29A-123.45', capacity: 16,
  templateCode: 'LIMO_16', isActive: true, everAssignedToTrip: false, seatLayoutId: 'layout',
  seats: [{ physicalSeatId: 'seat-id', label: 'SAVED-01', deck: 0, row: 1, column: 2 }],
}

afterEach(() => { vi.unstubAllGlobals(); vi.restoreAllMocks(); csrfManager.clearToken() })

type WriteFailure = { code: string; status: number; nextList: VehicleDetail[] }
function mockApi(initial: VehicleDetail[] = [], failure?: WriteFailure) {
  let list = initial
  const writes: { method: string; body: unknown }[] = []
  vi.stubGlobal('fetch', vi.fn(async (path: string, init?: RequestInit) => {
    const method = init?.method ?? 'GET'
    const body = init?.body ? JSON.parse(String(init.body)) : undefined
    let result: unknown
    let status = 200
    if (path === '/api/session/csrf') result = { headerName: 'X-CSRF-TOKEN', token: 'token' }
    else if (path.endsWith('/vehicle-layout-templates')) result = templates
    else if (method === 'GET') result = path.endsWith('/vehicles') ? list : list[0]
    else {
      writes.push({ method, body })
      if (failure) {
        status = failure.status
        result = { code: failure.code, message: 'Rejected', fieldErrors: [] }
        list = failure.nextList
      } else if (method === 'DELETE') {
        list = []
        return new Response(null, { status: 204 })
      } else {
        const detail = { ...vehicle, ...list[0], ...body } as VehicleDetail
        const template = templates.find(template => template.templateCode === body?.templateCode)
        if (method === 'PATCH' && template && template.templateCode !== list[0]?.templateCode) {
          detail.capacity = template.capacity
          detail.seatLayoutId = 'changed-layout'
          detail.seats = template.seats.map(seat => ({ ...seat, physicalSeatId: seat.label }))
        }
        result = detail
        list = [result as VehicleDetail]
        status = method === 'POST' ? 201 : 200
      }
    }
    return new Response(JSON.stringify(result), { status, headers: { 'Content-Type': 'application/json' } })
  }))
  return writes
}

it('creates from the API catalog, previews coordinates, and reopens the persisted layout', async () => {
  const writes = mockApi()
  render(<AdminVehiclePage />)
  fireEvent.click(await screen.findByRole('button', { name: 'Thêm xe' }))
  fireEvent.change(screen.getByLabelText('Mã xe'), { target: { value: vehicle.vehicleCode } })
  fireEvent.change(screen.getByLabelText('Biển số'), { target: { value: vehicle.licensePlate } })
  expect(within(screen.getByLabelText('Mẫu ghế')).getAllByRole('option')).toHaveLength(5)
  fireEvent.change(screen.getByLabelText('Mẫu ghế'), { target: { value: 'LIMO_16' } })
  const preview = screen.getByText('API-01')
  expect(preview.style.gridRow).toBe('3')
  expect(preview.style.gridColumn).toBe('4')
  fireEvent.click(screen.getByRole('button', { name: 'Lưu xe' }))
  await screen.findByText('Đã lưu xe.')
  expect(writes[0]).toEqual({ method: 'POST', body: { vehicleCode: 'BUS1', licensePlate: '29A-123.45', templateCode: 'LIMO_16' } })
  fireEvent.click(screen.getByRole('button', { name: /29A-123.45/ }))
  await screen.findByText('SAVED-01')
  expect(screen.queryByText('API-01')).toBeNull()
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  fireEvent.change(screen.getByLabelText('Mã xe'), { target: { value: 'BUS2' } })
  fireEvent.click(screen.getByLabelText('Hoạt động'))
  fireEvent.click(screen.getByRole('button', { name: 'Lưu xe' }))
  await waitFor(() => expect(writes[1]).toEqual({
    method: 'PATCH', body: { vehicleCode: 'BUS2', isActive: false },
  }))
  await screen.findByText('Đã lưu xe.')
  expect(screen.getByText('Ngừng hoạt động')).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Xóa xe' }))
  await screen.findByText('Đã xóa xe.')
  expect(writes[2].method).toBe('DELETE')
})

it('uses saved detail to lock template and hide deletion for assigned vehicles', async () => {
  const savedVehicle = { ...vehicle, everAssignedToTrip: true }
  const writes = mockApi([savedVehicle])
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  render(<AdminVehiclePage />)
  fireEvent.click(await screen.findByRole('button', { name: /29A-123.45/ }))
  await screen.findByText('SAVED-01')
  expect(screen.getByLabelText('Mẫu ghế').hasAttribute('disabled')).toBe(true)
  expect(screen.queryByRole('button', { name: 'Xóa xe' })).toBeNull()
  const saveButton = screen.getByRole<HTMLButtonElement>('button', { name: 'Lưu xe' })
  expect(saveButton.disabled).toBe(true)
  // Another Admin deactivates the vehicle after this screen loaded its details.
  savedVehicle.isActive = false
  fireEvent.change(screen.getByLabelText('Biển số'), { target: { value: '51A-123.45' } })
  fireEvent.click(screen.getByRole('button', { name: 'Lưu xe' }))
  await screen.findByText('Đã lưu xe.')
  expect(writes[0]).toEqual({ method: 'PATCH', body: { licensePlate: '51A-123.45' } })
  expect(screen.getByLabelText<HTMLInputElement>('Hoạt động').checked).toBe(false)
})

it('shows duplicate plate failure on the form and preserves input', async () => {
  mockApi([], { code: 'VEHICLE_LICENSE_PLATE_CONFLICT', status: 409, nextList: [] })
  render(<AdminVehiclePage />)
  fireEvent.click(await screen.findByRole('button', { name: 'Thêm xe' }))
  fireEvent.change(screen.getByLabelText('Mã xe'), { target: { value: 'BUS1' } })
  fireEvent.change(screen.getByLabelText('Biển số'), { target: { value: '29A-123.45' } })
  fireEvent.change(screen.getByLabelText('Mẫu ghế'), { target: { value: 'LIMO_16' } })
  fireEvent.click(screen.getByRole('button', { name: 'Lưu xe' }))
  expect((await screen.findByRole('alert')).textContent).toContain('Biển số xe đã tồn tại')
  expect((screen.getByLabelText('Biển số') as HTMLInputElement).value).toBe('29A-123.45')
  expect(screen.queryByText('Đã lưu xe.')).toBeNull()
})

it.each([
  { code: 'VEHICLE_LAYOUT_IMMUTABLE', action: 'Lưu xe', status: 409 },
  { code: 'VEHICLE_REFERENCED', action: 'Xóa xe', status: 409 },
  { code: 'VEHICLE_NOT_FOUND', action: 'Lưu xe', status: 404 },
])('reloads current server state after $code without replaying the write', async ({ code, action, status }) => {
  const missing = code === 'VEHICLE_NOT_FOUND'
  const current = { ...vehicle, everAssignedToTrip: true, isActive: false, vehicleCode: 'BUS-UPDATED' }
  const writes = mockApi([vehicle], { code, status, nextList: missing ? [] : [current] })
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  render(<AdminVehiclePage />)
  fireEvent.click(await screen.findByRole('button', { name: /29A-123.45/ }))
  await screen.findByText('SAVED-01')
  fireEvent.change(screen.getByLabelText('Mẫu ghế'), { target: { value: 'SEATED_29' } })
  fireEvent.click(screen.getByRole('button', { name: action }))
  expect((await screen.findByRole('alert')).textContent).toContain('Hãy tải lại danh sách')
  expect(writes).toHaveLength(1)

  fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
  if (missing) {
    await screen.findByText('Xe không còn tồn tại. Danh sách đã được cập nhật.')
    expect(screen.queryByRole('button', { name: /29A-123.45/ })).toBeNull()
    expect(screen.queryByLabelText('Mã xe')).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Thêm xe' }))
    expect((screen.getByLabelText('Mã xe') as HTMLInputElement).value).toBe('')
  } else {
    await screen.findByRole('button', { name: /BUS-UPDATED/ })
    expect((screen.getByLabelText('Mã xe') as HTMLInputElement).value).toBe('BUS-UPDATED')
    expect((screen.getByLabelText('Mẫu ghế') as HTMLSelectElement).value).toBe('LIMO_16')
    expect(screen.getByLabelText('Mẫu ghế').hasAttribute('disabled')).toBe(true)
    expect((screen.getByLabelText('Hoạt động') as HTMLInputElement).checked).toBe(false)
    expect(screen.queryByRole('button', { name: 'Xóa xe' })).toBeNull()
    expect(screen.getByText('SAVED-01')).toBeTruthy()
  }
  expect(screen.queryByRole('alert')).toBeNull()
  expect(writes).toHaveLength(1)
})

it('retries a failed list load and offers reload after success', async () => {
  const writes = mockApi([vehicle])
  vi.mocked(fetch).mockImplementationOnce(async () => new Response(JSON.stringify({
    code: 'INTERNAL_ERROR', message: 'Load failed', fieldErrors: [],
  }), { status: 500 }))
  render(<AdminVehiclePage />)
  await screen.findByRole('alert')
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
  await screen.findByRole('button', { name: /29A-123.45/ })
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
  await screen.findByRole('button', { name: /29A-123.45/ })
  expect(writes).toHaveLength(0)
})

it('changes an unassigned vehicle to SLEEPER_34 and renders both decks from API coordinates', async () => {
  const writes = mockApi([vehicle])
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  render(<AdminVehiclePage />)
  fireEvent.click(await screen.findByRole('button', { name: /29A-123.45/ }))
  await screen.findByText('SAVED-01')
  fireEvent.change(screen.getByLabelText('Mẫu ghế'), { target: { value: 'SLEEPER_34' } })
  const layout = screen.getByLabelText('Sơ đồ ghế')
  expect(within(layout).getByText('Tầng 1')).toBeTruthy()
  expect(within(layout).getByText('Tầng 2')).toBeTruthy()
  expect(within(layout).getAllByText(/^[LU]\d{2}$/)).toHaveLength(34)
  expect(within(layout).getByText('U03').style.gridColumn).toBe('5')
  fireEvent.click(screen.getByRole('button', { name: 'Lưu xe' }))
  await screen.findByText('Đã lưu xe.')
  expect(writes).toEqual([{ method: 'PATCH', body: {
    templateCode: 'SLEEPER_34',
  } }])
  expect(screen.getByRole('heading', { name: 'Sơ đồ ghế · 34 chỗ' })).toBeTruthy()
  expect(within(screen.getByLabelText('Sơ đồ ghế')).getAllByText(/^[LU]\d{2}$/)).toHaveLength(34)
})

it('edits a legacy vehicle without resubmitting its unsupported template code', async () => {
  const writes = mockApi([{ ...vehicle, templateCode: 'SEATED_6_1_DECK', capacity: 6 }])
  vi.spyOn(window, 'confirm').mockReturnValue(true)
  render(<AdminVehiclePage />)
  fireEvent.click(await screen.findByRole('button', { name: /29A-123.45/ }))
  await screen.findByText('SAVED-01')
  expect((screen.getByLabelText('Mẫu ghế') as HTMLSelectElement).value).toBe('SEATED_6_1_DECK')
  fireEvent.change(screen.getByLabelText('Mã xe'), { target: { value: 'LEGACY-UPDATED' } })
  fireEvent.click(screen.getByRole('button', { name: 'Lưu xe' }))
  await screen.findByText('Đã lưu xe.')
  expect(writes).toEqual([{ method: 'PATCH', body: {
    vehicleCode: 'LEGACY-UPDATED',
  } }])
  expect(screen.getByText('SAVED-01')).toBeTruthy()
})

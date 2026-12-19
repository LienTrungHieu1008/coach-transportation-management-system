import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { csrfManager } from '../../shared/api/httpClient'
import { details } from '../../test/journeyFixtures'
import { StaffTripStatusPage } from './StaffTripStatusPage'

it.each([200, 409])('handles HTTP %i when staff starts a trip', async status => {
  csrfManager.clearToken()
  const fetcher = vi.fn()
    .mockResolvedValueOnce(Response.json({ ...details, selectedSegment: null }))
    .mockResolvedValueOnce(Response.json({ token: 'test-token', headerName: 'X-CSRF-TOKEN' }))
    .mockResolvedValueOnce(status === 200
      ? Response.json({ tripId: details.tripId, status: 'Departed' })
      : Response.json({ code: 'STATUS_CHANGED', message: 'Changed', fieldErrors: [] }, { status }))
  vi.stubGlobal('fetch', fetcher)

  render(<StaffTripStatusPage />)
  fireEvent.change(screen.getByLabelText('Trip ID (UUID)'), { target: { value: details.tripId } })
  fireEvent.click(screen.getByRole('button', { name: 'Xem chuyến' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Khởi hành' }))

  if (status === 200) {
    expect(await screen.findByText('Đã khởi hành')).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Hoàn thành' })).toBeTruthy()
  } else {
    expect((await screen.findByRole('alert')).textContent).toContain('Bấm Xem chuyến để tải lại')
    expect(screen.queryByRole('button', { name: 'Khởi hành' })).toBeNull()
  }
  const [path, request] = fetcher.mock.calls[2]
  expect(path).toBe(`/api/v1/staff/trips/${details.tripId}/status`)
  expect(request.method).toBe('PATCH')
  expect(new Headers(request.headers).get('X-CSRF-TOKEN')).toBe('test-token')
  expect(JSON.parse(request.body)).toEqual({ reviewedStatus: 'Scheduled', nextStatus: 'Departed' })
})

it('requires a reason and reuses the cancellation operation ID on retry', async () => {
  csrfManager.clearToken()
  const fetcher = vi.fn()
    .mockResolvedValueOnce(Response.json({ ...details, selectedSegment: null }))
    .mockResolvedValueOnce(Response.json({ token: 'test-token', headerName: 'X-CSRF-TOKEN' }))
    .mockRejectedValueOnce(new Error('Connection interrupted'))
    .mockResolvedValueOnce(Response.json({ tripId: details.tripId, status: 'Cancelled' }))
  vi.stubGlobal('fetch', fetcher)

  render(<StaffTripStatusPage />)
  fireEvent.change(screen.getByLabelText('Trip ID (UUID)'), { target: { value: details.tripId } })
  fireEvent.click(screen.getByRole('button', { name: 'Xem chuyến' }))
  fireEvent.click(await screen.findByText('Hủy chuyến', { selector: 'summary' }))
  const cancel = await screen.findByRole<HTMLButtonElement>('button', { name: 'Xác nhận hủy chuyến' })
  expect(cancel.disabled).toBe(true)
  fireEvent.change(screen.getByLabelText('Lý do hủy chuyến'), { target: { value: '  Xe không thể vận hành  ' } })
  fireEvent.click(cancel)
  await screen.findByRole('alert')
  fireEvent.click(cancel)

  expect(await screen.findByText('Đã hủy')).toBeTruthy()
  const firstRequest = JSON.parse(fetcher.mock.calls[2][1].body)
  expect(firstRequest).toEqual({
    reviewedStatus: 'Scheduled',
    nextStatus: 'Cancelled',
    cancellationReason: 'Xe không thể vận hành',
    operationId: expect.stringMatching(/^[0-9a-f-]{36}$/),
  })
  expect(JSON.parse(fetcher.mock.calls[3][1].body)).toEqual(firstRequest)
})

it('explains the expected ID and does not look up a short trip code', async () => {
  const fetcher = vi.fn().mockResolvedValueOnce(Response.json({ ...details, selectedSegment: null }))
  vi.stubGlobal('fetch', fetcher)

  render(<StaffTripStatusPage />)
  const input = screen.getByLabelText('Trip ID (UUID)')
  fireEvent.change(input, { target: { value: 'DEMO-002' } })
  fireEvent.click(screen.getByRole('button', { name: 'Xem chuyến' }))
  expect(screen.getByRole('alert').textContent).toContain('36 ký tự')
  expect(fetcher).not.toHaveBeenCalled()

  fireEvent.change(input, { target: { value: ` ${details.tripId.toUpperCase()} ` } })
  fireEvent.click(screen.getByRole('button', { name: 'Xem chuyến' }))
  await screen.findByRole('button', { name: 'Khởi hành' })
  expect(fetcher.mock.calls[0][0]).toBe(`/api/v1/trips/${details.tripId}`)
})

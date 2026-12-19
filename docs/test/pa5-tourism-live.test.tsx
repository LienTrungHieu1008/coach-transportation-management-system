import { fireEvent, render, screen, within } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import App from './App'
import { vietnamDate } from './features/journey/useJourneyState'

it.each([['Da Lat', 'Đà Lạt - Bến xe Liên tỉnh'], ['Lagi', 'La Gi - Bến xe La Gi']])('searches %s through the Vite proxy and opens a real seat map', async (query, name) => {
  vi.stubEnv('VITE_TOURISM_DEMO', 'true')
  const nativeFetch = globalThis.fetch
  vi.stubGlobal('fetch', (input: string, init?: RequestInit) =>
    nativeFetch(new URL(input, 'http://127.0.0.1:15173'), init))
  window.history.replaceState(null, '', '/')
  render(<App />)
  expect(screen.getByText(/Dữ liệu mô phỏng · Lịch và giá/)).toBeTruthy()
  const from = screen.getByLabelText('Điểm đón')
  const to = screen.getByLabelText('Điểm trả')
  const origin = await within(from).findByRole<HTMLOptionElement>('option', {name: /TP.HCM - Bến xe Miền Đông/})
  fireEvent.change(from, { target: { value: origin.value } })
  fireEvent.change(screen.getByLabelText('Lọc điểm trả'), { target: { value: query } })
  const dest = await within(to).findByRole<HTMLOptionElement>('option', {name})
  expect(within(to).queryByRole('option', {name: /Vĩnh Hy/})).toBeNull()
  fireEvent.change(to, { target: { value: dest.value } })
  fireEvent.change(screen.getByLabelText('Ngày lên xe'), {target: {value: vietnamDate(new Date(Date.now()+86400000))}})
  fireEvent.submit(to.closest('form')!)
  const buttons = await screen.findAllByRole('button', {name: /Xem chi tiết/})
  expect(buttons).toHaveLength(3)
  fireEvent.click(buttons[0])
  fireEvent.click(await screen.findByRole('button', {name: /Xem tình trạng ghế/}))
  expect(await screen.findByLabelText(/Ghế S01:/)).toBeTruthy()
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

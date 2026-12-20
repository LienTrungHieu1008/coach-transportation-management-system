import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import App from './App'

afterEach(() => {
  vi.unstubAllGlobals()
  vi.unstubAllEnvs()
})

it.each([['Da Lat', 'Đà Lạt - Bến xe Liên tỉnh'], ['Lagi', 'La Gi - Bến xe La Gi']])('searches %s through the local web proxy and opens a real seat map', async (query, name) => {
  vi.stubEnv('VITE_TOURISM_DEMO', 'true')
  const nativeFetch = globalThis.fetch
  vi.stubGlobal('fetch', (input: string, init?: RequestInit) =>
    nativeFetch(new URL(input, 'http://127.0.0.1:15173'), init))
  window.history.replaceState(null, '', '/')
  render(<App />)
  expect(screen.queryByText(/Dữ liệu mô phỏng · Lịch và giá/)).toBeNull()
  const from = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')
  const to = screen.getByLabelText<HTMLInputElement>('Điểm trả')
  await waitFor(() => expect(from.disabled).toBe(false))
  fireEvent.focus(from)
  fireEvent.mouseDown(await screen.findByRole('option', { name: /TP.HCM - Bến xe Miền Đông/ }))
  fireEvent.focus(to)
  fireEvent.change(to, { target: { value: query } })
  const dest = await screen.findByRole('option', { name: (_accessibleName, option) => option?.textContent?.includes(name) ?? false })
  expect(screen.queryByRole('option', { name: /Vĩnh Hy/ })).toBeNull()
  fireEvent.mouseDown(dest)
  fireEvent.change(screen.getByLabelText('Ngày lên xe'), { target: { value: '2026-12-21' } })
  fireEvent.submit(to.closest('form')!)
  const buttons = await screen.findAllByRole('button', {name: /Xem chi tiết/})
  expect(buttons).toHaveLength(3)
  expect(screen.queryByText(/^Dữ liệu mô phỏng\s*[-‐‑‒–—―−]/)).toBeNull()
  fireEvent.click(buttons[1])
  fireEvent.click(await screen.findByRole('button', {name: /Xem tình trạng ghế/}))
  expect(await screen.findByLabelText(/Ghế S01:/)).toBeTruthy()
  expect(screen.getAllByLabelText(/^Ghế S\d+:/)).toHaveLength(16)
})

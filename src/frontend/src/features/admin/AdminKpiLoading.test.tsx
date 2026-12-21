import { render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { AdminRouteStopPage } from './AdminRouteStopPage'
import { AdminScheduleTripPage } from './AdminScheduleTripPage'

afterEach(() => { vi.unstubAllGlobals() })

it.each([
  [AdminRouteStopPage, 'Thống kê tuyến và điểm dừng'],
  [AdminScheduleTripPage, 'Tóm tắt vận hành'],
] as const)('distinguishes loading, failure and actual zero in %s', async (Page, summary) => {
  for (const status of [500, 200]) {
    let finish = () => {}
    const pending = new Promise<void>(resolve => { finish = resolve })
    vi.stubGlobal('fetch', vi.fn(async () => {
      await pending
      return Response.json(status === 200 ? [] : { message: 'Load failed' }, { status })
    }))

    const { unmount } = render(<Page />)
    const kpis = within(screen.getByLabelText(summary))
    expect(kpis.getAllByText('Đang tải…')).toHaveLength(4)
    expect(kpis.queryByText('0')).toBeNull()

    finish()
    expect(await kpis.findAllByText(status === 200 ? '0' : 'Chưa có dữ liệu')).toHaveLength(4)
    unmount()
  }
})

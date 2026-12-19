import { fireEvent, render, screen } from '@testing-library/react'
import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import type { StopOption } from '../../shared/api/journeyTypes'
import { StopCombobox } from './StopCombobox'

const sampleStops: StopOption[] = [
  { id: 'stop-hcm', name: 'TP.HCM - Bến xe Miền Đông' },
  { id: 'stop-dl', name: 'Đà Lạt - Bến xe Liên tỉnh' },
  { id: 'stop-dn', name: 'Đà Nẵng - Bến xe Trung tâm' },
  { id: 'stop-ct', name: 'Cần Thơ - Bến xe Trung tâm' },
]

function Harness({ initialValue = '', otherStopId = '' }: { initialValue?: string; otherStopId?: string }) {
  const [value, setValue] = useState(initialValue)
  return (
    <div>
      <label htmlFor="test-stop">Điểm xuất phát</label>
      <StopCombobox
        id="test-stop"
        label="Điểm xuất phát"
        placeholder="Chọn điểm xuất phát"
        value={value}
        stops={sampleStops}
        otherStopId={otherStopId}
        iconName="bus"
        onChange={setValue}
      />
      <output data-testid="selected-id">{value}</output>
    </div>
  )
}

describe('StopCombobox', () => {
  it('opens all stops on click and filters by partial and Vietnamese diacritic-insensitive input', () => {
    render(<Harness />)
    const input = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')

    fireEvent.focus(input)
    expect(screen.getAllByRole('option')).toHaveLength(4)

    fireEvent.change(input, { target: { value: 'da lat' } })
    const filtered = screen.getAllByRole('option')
    expect(filtered).toHaveLength(1)
    expect(filtered[0].textContent).toContain('Đà Lạt - Bến xe Liên tỉnh')

    fireEvent.mouseDown(filtered[0])
    expect(input.value).toBe('Đà Lạt - Bến xe Liên tỉnh')
    expect(screen.getByTestId('selected-id').textContent).toBe('stop-dl')
    expect(screen.queryByRole('listbox')).toBeNull()
  })

  it('supports keyboard navigation, Enter selection, and clear button', () => {
    render(<Harness />)
    const input = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')

    fireEvent.focus(input)
    fireEvent.keyDown(input, { key: 'ArrowDown' })
    fireEvent.keyDown(input, { key: 'ArrowDown' })
    fireEvent.keyDown(input, { key: 'Enter' })

    expect(input.value).toBe('Đà Nẵng - Bến xe Trung tâm')
    expect(screen.getByTestId('selected-id').textContent).toBe('stop-dn')

    fireEvent.click(screen.getByRole('button', { name: 'Xóa điểm xuất phát' }))
    expect(input.value).toBe('')
    expect(screen.getByTestId('selected-id').textContent).toBe('')
    expect(screen.getByRole('listbox')).toBeTruthy()
  })

  it('shows a friendly empty state when no stop matches and reverts uncommitted text on blur', () => {
    render(<Harness initialValue="stop-hcm" />)
    const input = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')

    fireEvent.focus(input)
    fireEvent.change(input, { target: { value: 'Không tồn tại xyz' } })

    expect(screen.queryByRole('listbox')).toBeNull()
    expect(screen.getByText('Không tìm thấy địa danh phù hợp')).toBeTruthy()

    fireEvent.blur(input)
    expect(input.value).toBe('TP.HCM - Bến xe Miền Đông')
    expect(screen.getByTestId('selected-id').textContent).toBe('stop-hcm')
  })

  it('highlights the option already chosen in the other stop field', () => {
    render(<Harness otherStopId="stop-ct" />)
    const input = screen.getByLabelText<HTMLInputElement>('Điểm xuất phát')

    fireEvent.focus(input)
    expect(screen.getByText('Đang chọn ở điểm còn lại')).toBeTruthy()
  })
})

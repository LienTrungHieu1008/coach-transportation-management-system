import { useEffect, useId, useMemo, useRef, useState, type KeyboardEvent } from 'react'
import type { StopOption } from '../../shared/api/journeyTypes'
import { JourneyIcon } from './JourneyIcon'
import { normalizeStopSearchText } from './stopSearch'

function findMatchRange(text: string, query: string): [number, number] | null {
  const trimmed = query.trim()
  if (!trimmed) return null

  const directIdx = text.toLowerCase().indexOf(trimmed.toLowerCase())
  if (directIdx !== -1) {
    return [directIdx, directIdx + trimmed.length]
  }

  const normalizedQuery = normalizeStopSearchText(trimmed)
  if (!normalizedQuery) return null

  const chars = Array.from(text)
  let normalizedText = ''
  const charStarts: number[] = []
  const charEnds: number[] = []
  let offset = 0

  for (const ch of chars) {
    const normCh = ch
      .normalize('NFD')
      .replace(/[\u0300-\u036f]/g, '')
      .replace(/đ/g, 'd')
      .replace(/Đ/g, 'D')
      .toLowerCase()
    for (let i = 0; i < normCh.length; i += 1) {
      normalizedText += normCh[i]
      charStarts.push(offset)
      charEnds.push(offset + ch.length)
    }
    offset += ch.length
  }

  const normIdx = normalizedText.indexOf(normalizedQuery)
  if (normIdx === -1) return null

  const start = charStarts[normIdx]
  const end = charEnds[normIdx + normalizedQuery.length - 1]
  return [start, end]
}

function HighlightedStopName({ name, query }: { name: string; query: string }) {
  const range = findMatchRange(name, query)
  if (!range) return <>{name}</>

  const [start, end] = range
  return (
    <>
      {name.slice(0, start)}
      <mark className="stop-combobox-match">{name.slice(start, end)}</mark>
      {name.slice(end)}
    </>
  )
}

export type StopComboboxProps = {
  id: string
  label: string
  placeholder: string
  value: string
  stops: StopOption[]
  disabled?: boolean
  otherStopId?: string
  iconName: 'bus' | 'pin'
  onChange: (stopId: string) => void
}

export function StopCombobox({
  id,
  label,
  placeholder,
  value,
  stops,
  disabled = false,
  otherStopId,
  iconName,
  onChange,
}: StopComboboxProps) {
  const [isOpen, setIsOpen] = useState(false)
  const [isFiltering, setIsFiltering] = useState(false)
  const [searchText, setSearchText] = useState('')
  const [activeIndex, setActiveIndex] = useState(0)

  const wrapperRef = useRef<HTMLDivElement>(null)
  const inputRef = useRef<HTMLInputElement>(null)
  const optionRefs = useRef<Array<HTMLLIElement | null>>([])
  const reactId = useId()
  const listboxId = `${id}-listbox-${reactId}`

  const selectedStop = useMemo(
    () => stops.find(stop => stop.id === value) ?? null,
    [stops, value],
  )

  const displayValue = isFiltering ? searchText : (selectedStop?.name ?? '')
  const activeQuery = isFiltering ? searchText : ''

  const filteredStops = useMemo(() => {
    const trimmed = activeQuery.trim()
    if (!trimmed) return stops

    const normalizedQuery = normalizeStopSearchText(trimmed)
    const compactQuery = normalizedQuery.replace(/[^a-z0-9]/g, '')
    return stops.filter(stop => {
      const normalizedName = normalizeStopSearchText(stop.name)
      return normalizedName.includes(normalizedQuery)
        || (compactQuery.length > 0 && normalizedName.replace(/[^a-z0-9]/g, '').includes(compactQuery))
    })
  }, [stops, activeQuery])

  const safeActiveIndex = filteredStops.length === 0
    ? -1
    : Math.min(Math.max(activeIndex, 0), filteredStops.length - 1)

  useEffect(() => {
    if (!isOpen) return
    const handlePointerDown = (event: MouseEvent) => {
      if (wrapperRef.current && !wrapperRef.current.contains(event.target as Node)) {
        if (isFiltering && searchText.trim()) {
          const normalized = normalizeStopSearchText(searchText)
          const exact = stops.find(stop => normalizeStopSearchText(stop.name) === normalized)
          if (exact) {
            onChange(exact.id)
          }
        }
        setIsFiltering(false)
        setSearchText('')
        setIsOpen(false)
      }
    }
    document.addEventListener('mousedown', handlePointerDown)
    return () => document.removeEventListener('mousedown', handlePointerDown)
  }, [isOpen, isFiltering, searchText, stops, onChange])

  useEffect(() => {
    if (!isOpen || safeActiveIndex < 0) return
    optionRefs.current[safeActiveIndex]?.scrollIntoView?.({ block: 'nearest' })
  }, [isOpen, safeActiveIndex])

  function openDropdown() {
    if (disabled) return
    setIsOpen(true)
    const selectedIdx = value ? filteredStops.findIndex(stop => stop.id === value) : 0
    setActiveIndex(selectedIdx >= 0 ? selectedIdx : 0)
  }

  function selectStop(stop: StopOption) {
    onChange(stop.id)
    setIsFiltering(false)
    setSearchText('')
    setIsOpen(false)
  }

  function clearSelection() {
    onChange('')
    setIsFiltering(false)
    setSearchText('')
    setIsOpen(true)
    setActiveIndex(0)
    inputRef.current?.focus()
  }

  function handleKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (disabled) return

    if (event.key === 'ArrowDown') {
      event.preventDefault()
      if (!isOpen) {
        openDropdown()
        return
      }
      if (filteredStops.length > 0) {
        setActiveIndex(prev => (prev + 1) % filteredStops.length)
      }
      return
    }

    if (event.key === 'ArrowUp') {
      event.preventDefault()
      if (!isOpen) {
        openDropdown()
        return
      }
      if (filteredStops.length > 0) {
        setActiveIndex(prev => (prev - 1 + filteredStops.length) % filteredStops.length)
      }
      return
    }

    if (event.key === 'Enter') {
      if (isOpen && safeActiveIndex >= 0 && filteredStops[safeActiveIndex]) {
        event.preventDefault()
        selectStop(filteredStops[safeActiveIndex])
      }
      return
    }

    if (event.key === 'Escape') {
      if (isOpen) {
        event.preventDefault()
        setIsOpen(false)
        setIsFiltering(false)
        setSearchText('')
      }
    }
  }

  const hasClearableValue = !disabled && (Boolean(value) || (isFiltering && searchText.length > 0))
  const activeOptionId = isOpen && safeActiveIndex >= 0 ? `${id}-option-${safeActiveIndex}` : undefined

  return (
    <div
      ref={wrapperRef}
      className={`stop-combobox ${isOpen ? 'is-open' : ''} ${disabled ? 'is-disabled' : ''}`}
    >
      <div className="stop-combobox-control">
        <input
          ref={inputRef}
          id={id}
          type="text"
          role="combobox"
          autoComplete="off"
          aria-autocomplete="list"
          aria-expanded={isOpen}
          aria-controls={listboxId}
          aria-activedescendant={activeOptionId}
          placeholder={placeholder}
          value={displayValue}
          disabled={disabled}
          onFocus={openDropdown}
          onClick={openDropdown}
          onChange={event => {
            const nextText = event.target.value
            setIsOpen(true)
            setIsFiltering(true)
            setSearchText(nextText)
            setActiveIndex(0)
            if (nextText.trim() === '' && value !== '') {
              onChange('')
            }
          }}
          onKeyDown={handleKeyDown}
          onBlur={event => {
            if (wrapperRef.current?.contains(event.relatedTarget as Node)) return
            if (isFiltering && searchText.trim()) {
              const normalized = normalizeStopSearchText(searchText)
              const exact = stops.find(stop => normalizeStopSearchText(stop.name) === normalized)
              if (exact) {
                onChange(exact.id)
              }
            }
            setIsFiltering(false)
            setSearchText('')
            setIsOpen(false)
          }}
        />

        <div className="stop-combobox-actions">
          {hasClearableValue && (
            <button
              type="button"
              className="stop-combobox-clear"
              aria-label={`Xóa ${label.toLowerCase()}`}
              tabIndex={-1}
              onMouseDown={event => event.preventDefault()}
              onClick={clearSelection}
            >
              <JourneyIcon name="close" />
            </button>
          )}
          <button
            type="button"
            className="stop-combobox-toggle"
            aria-label={isOpen ? `Đóng danh sách ${label.toLowerCase()}` : `Mở danh sách ${label.toLowerCase()}`}
            tabIndex={-1}
            disabled={disabled}
            onMouseDown={event => event.preventDefault()}
            onClick={() => {
              if (isOpen) {
                setIsOpen(false)
                setIsFiltering(false)
                setSearchText('')
              } else {
                inputRef.current?.focus()
                openDropdown()
              }
            }}
          >
            <svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round">
              <path d="m6 9 6 6 6-6" />
            </svg>
          </button>
        </div>
      </div>

      {isOpen && !disabled && (
        <div className="stop-combobox-dropdown">
          <div className="stop-combobox-header">
            <span>
              {activeQuery.trim()
                ? `Tìm thấy ${filteredStops.length} điểm phù hợp`
                : `Danh sách điểm phục vụ`}
            </span>
          </div>

          {filteredStops.length === 0 ? (
            <div className="stop-combobox-empty" role="status">
              <span className="stop-combobox-empty-icon" aria-hidden="true">
                <JourneyIcon name="search" />
              </span>
              <div>
                <b>Không tìm thấy địa danh phù hợp</b>
                <p>Thử nhập tên tỉnh, thành phố hoặc bến xe khác.</p>
              </div>
            </div>
          ) : (
            <ul
              id={listboxId}
              role="listbox"
              aria-label={label}
              className="stop-combobox-list"
            >
              {filteredStops.map((stop, idx) => {
                const isSelected = stop.id === value
                const isActive = idx === safeActiveIndex
                const isSameAsOther = Boolean(otherStopId && stop.id === otherStopId)
                return (
                  <li
                    key={stop.id}
                    ref={el => { optionRefs.current[idx] = el }}
                    id={`${id}-option-${idx}`}
                    role="option"
                    aria-selected={isSelected}
                    className={`stop-combobox-option ${isSelected ? 'is-selected' : ''} ${isActive ? 'is-active' : ''}`}
                    onMouseDown={event => {
                      event.preventDefault()
                      selectStop(stop)
                    }}
                    onMouseEnter={() => setActiveIndex(idx)}
                  >
                    <span className="stop-combobox-option-icon" aria-hidden="true">
                      <JourneyIcon name={iconName} />
                    </span>
                    <span className="stop-combobox-option-body">
                      <span className="stop-combobox-option-name">
                        <HighlightedStopName name={stop.name} query={activeQuery} />
                      </span>
                      {isSameAsOther && (
                        <span className="stop-combobox-option-hint">
                          Đang chọn ở điểm còn lại
                        </span>
                      )}
                    </span>
                    {isSelected && (
                      <span className="stop-combobox-option-check" aria-hidden="true">
                        <JourneyIcon name="check" />
                      </span>
                    )}
                  </li>
                )
              })}
            </ul>
          )}
        </div>
      )}
    </div>
  )
}

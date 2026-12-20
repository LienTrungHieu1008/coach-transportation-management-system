import { JourneyIcon } from '../journey/JourneyIcon'
import { countdown, label, type Summary } from './bookingApi'

const clock = new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit' })
const date = new Intl.DateTimeFormat('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short' })

export function BookingJourney({ booking }: { booking: Summary }) {
  const start = new Date(booking.boardingTime)
  const end = new Date(booking.alightingTime)
  return <div className="bk-route">
    <div><strong>{clock.format(start)}</strong><b>{booking.journey.fromStopName}</b><small>{date.format(start)}</small></div>
    <span><JourneyIcon name="bus" /></span>
    <div><strong>{clock.format(end)}</strong><b>{booking.journey.toStopName}</b><small>{date.format(end)}</small></div>
  </div>
}

export function TicketJourney({ booking }: { booking: Summary }) {
  const start = new Date(booking.boardingTime)
  const end = new Date(booking.alightingTime)
  return <>
    <div><small>Điểm đi</small><b>{booking.journey.fromStopName}</b></div>
    <div><small>Giờ đi · {date.format(start)}</small><strong>{clock.format(start)}</strong></div>
    <div><small>Điểm đến</small><b>{booking.journey.toStopName}</b></div>
    <div><small>Giờ đến · {date.format(end)}</small><strong>{clock.format(end)}</strong></div>
  </>
}

export function Badge({ status }: { status: string }) {
  const icon = ['Confirmed', 'Valid', 'CheckedIn', 'Succeeded'].includes(status) ? 'check'
    : ['Cancelled', 'Failed'].includes(status) ? 'close' : 'clock'
  return <span className="bk-badge" data-state={status}>
    <JourneyIcon name={icon} />{status === 'Pending' ? 'Đang giữ chỗ' : label(status)}
  </span>
}

export function HoldTimer({ left }: { left: number }) {
  return <div className="bk-timer" data-urgency={left < 60000 ? 'high' : left < 120000 ? 'medium' : 'normal'}>
    <div><JourneyIcon name="clock" />{left ? 'Thời gian giữ ghế' : 'Đã hết hạn giữ ghế'}<strong>{countdown(left)}</strong></div>
    <progress aria-label="Thời gian giữ ghế còn lại" max={600000} value={left} />
  </div>
}
